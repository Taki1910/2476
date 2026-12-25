package com.shoecommerce.payment;

import java.time.Clock;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import com.shoecommerce.audit.AuditWriter;
import com.shoecommerce.branch.LocationRepository;
import com.shoecommerce.identity.AuthorizationPolicy;
import com.shoecommerce.identity.PermissionCode;
import com.shoecommerce.identity.SessionPrincipal;
import com.shoecommerce.identity.UserAccountRepository;
import com.shoecommerce.order.CustomerOrderRepository;

@Service
public class DetachedRefundEvidenceService {
    public enum Disposition { UNCORRELATED, MATCHED, REVIEW_REQUIRED }

    private final VnPayDetachedRefundVerifier verifier;
    private final PaymentAttemptRepository captures;
    private final PaymentRepository payments;
    private final CustomerOrderRepository orders;
    private final AuthorizationPolicy authorization;
    private final UserAccountRepository accounts;
    private final LocationRepository locations;
    private final RefundCaseStore cases;
    private final AuditWriter audit;
    private final Clock clock;
    private final TransactionTemplate transaction;

    DetachedRefundEvidenceService(VnPayDetachedRefundVerifier verifier, PaymentAttemptRepository captures,
            PaymentRepository payments, CustomerOrderRepository orders, AuthorizationPolicy authorization,
            UserAccountRepository accounts, LocationRepository locations, RefundCaseStore cases,
            AuditWriter audit, Clock clock, PlatformTransactionManager manager) {
        this.verifier = verifier;
        this.captures = captures;
        this.payments = payments;
        this.orders = orders;
        this.authorization = authorization;
        this.accounts = accounts;
        this.locations = locations;
        this.cases = cases;
        this.audit = audit;
        this.clock = clock;
        this.transaction = new TransactionTemplate(manager);
    }

    @Transactional(propagation = Propagation.NEVER)
    public Disposition observe(SessionPrincipal actor, String signedResponse) {
        return observe(actor, null, signedResponse);
    }

    @Transactional(propagation = Propagation.NEVER)
    public Disposition observeForOrder(SessionPrincipal actor, UUID orderId, String signedResponse) {
        return observe(actor, orderId, signedResponse);
    }

    private Disposition observe(SessionPrincipal actor, UUID expectedOrderId, String signedResponse) {
        authorization.requirePermission(actor, PermissionCode.PAYMENT_RECONCILE);
        var evidence = verifier.verify(signedResponse);
        UUID orderId = captures.findPublicIdByMerchantReference(evidence.captureReference())
                .flatMap(captures::findOrderPublicId).orElse(null);
        if (orderId == null || (expectedOrderId != null && !expectedOrderId.equals(orderId))) return Disposition.UNCORRELATED;
        return transaction.execute(status -> observeLocked(actor, orderId, evidence));
    }

    private Disposition observeLocked(SessionPrincipal actor, UUID orderId, VnPayDetachedRefundVerifier.Evidence evidence) {
        accounts.findByPublicIdForUpdate(actor.publicId()).orElseThrow();
        authorization.requirePermission(actor, PermissionCode.PAYMENT_RECONCILE);
        var order = orders.findLockedByPublicId(orderId).orElseThrow();
        UUID locationId = order.paymentFacts().locationId();
        authorization.requireLocationAccess(actor, locationId);
        var payment = payments.findLockedByOrderId(orderId).orElseThrow();
        var capture = captures.findByPaymentAndStatus(payment, PaymentAttempt.Status.SUCCEEDED).orElse(null);
        if (capture == null || !"VNPAY".equals(capture.provider()) || !"VND".equals(capture.currency())
                || !evidence.captureReference().equals(capture.merchantTransactionReference())) {
            return Disposition.UNCORRELATED;
        }

        var prior = cases.findVerifiedEvidence(payment.publicId(), evidence.result().evidenceHash());
        if (prior != null) return prior;
        var reversal = cases.matchReversal(payment.publicId(), evidence);
        UUID attemptId = reversal == null ? null : reversal.attemptId();
        var disposition = reversal != null && reversal.agreesWith(evidence.result())
                ? Disposition.MATCHED : Disposition.REVIEW_REQUIRED;
        var now = clock.instant();
        cases.recordVerifiedEvidence(payment.publicId(), attemptId, actor.publicId(), evidence, disposition, now);
        if (disposition == Disposition.REVIEW_REQUIRED) {
            cases.recordConflict(payment.publicId(), attemptId, evidence.result(), now);
        }
        var location = locations.findByPublicId(locationId).orElseThrow();
        audit.append(actor, "VERIFIED_REFUND_EVIDENCE_OBSERVED", "PAYMENT", payment.publicId(), location.branchId(),
                location.id(), Map.of("disposition", disposition.name(), "evidenceHash", evidence.result().evidenceHash()));
        return disposition;
    }
}
