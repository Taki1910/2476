package com.shoecommerce.payment;

import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Supplier;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import com.shoecommerce.identity.AuthorizationPolicy;
import com.shoecommerce.identity.PermissionCode;
import com.shoecommerce.identity.SessionPrincipal;
import com.shoecommerce.identity.UserAccountRepository;
import com.shoecommerce.platform.api.BusinessConflictException;
import com.shoecommerce.platform.api.InvalidRequestException;

@Service
public class RefundReconciliationService {
    public static final Duration GRACE_WINDOW = Duration.ofMinutes(2);
    public enum Outcome { SUCCEEDED, DEFINITIVE_FAILED }
    public enum Source { PROVIDER_EVIDENCE, NOT_DISPATCHED }

    /** The operator verifies these values against the provider's settlement record. */
    public record Evidence(Outcome outcome, String merchantCode, String captureReference, String merchantRequestReference,
            VoidProvider.ReversalType reversalType, long amountVnd, String settlementReference, String evidenceHash) { }
    public record Resolution(UUID attemptId, Outcome outcome, Instant resolvedAt, Source source) { }

    private final AuthorizationPolicy authorization;
    private final UserAccountRepository accounts;
    private final RefundCaseStore cases;
    private final VoidResultService results;
    private final TransactionTemplate transactions;
    private final VoidAttemptRepository attempts;

    RefundReconciliationService(AuthorizationPolicy authorization, UserAccountRepository accounts, RefundCaseStore cases,
            VoidResultService results, PlatformTransactionManager manager, VoidAttemptRepository attempts) {
        this.authorization = authorization;
        this.accounts = accounts;
        this.cases = cases;
        this.results = results;
        this.transactions = new TransactionTemplate(manager);
        this.attempts = attempts;
    }

    @Transactional(propagation = Propagation.NEVER)
    public Resolution reconcile(UUID orderId, UUID returnId, UUID operationId, UUID attemptId,
            SessionPrincipal actor, String key, Evidence submitted) {
        authorizeCommand(actor, key);
        Evidence evidence = validate(submitted);
        String fingerprint = VnPayCrypto.sha256(orderId + "|" + returnId + "|" + operationId + "|" + attemptId
                + "|" + evidence.outcome() + "|" + evidence.merchantCode() + "|" + evidence.captureReference()
                + "|" + evidence.merchantRequestReference() + "|" + evidence.reversalType().vnpCode() + "|" + evidence.amountVnd()
                + "|" + evidence.settlementReference() + "|" + evidence.evidenceHash());
        Resolution resolution;
        try {
            resolution = executeDecision(actor, key, fingerprint,
                    () -> results.reconcileRefund(orderId, returnId, operationId, attemptId, actor, key, fingerprint, evidence));
        } catch (DataIntegrityViolationException failure) {
            if (evidence.outcome() == Outcome.SUCCEEDED && attempts.existsByProviderTransactionNoAndPublicIdNot(
                    evidence.settlementReference(), attemptId)) {
                throw new BusinessConflictException("REFUND_SETTLEMENT_CONFLICT", "The settlement reference belongs to another reversal.");
            }
            throw failure;
        }
        if (resolution == null) {
            // Stored provider evidence was applied and committed before rejecting the manual override.
            throw new BusinessConflictException("REFUND_ALREADY_RESOLVED", "Provider evidence already resolved this refund.");
        }
        return resolution;
    }

    @Transactional(propagation = Propagation.NEVER)
    public Resolution cancelUndispatched(UUID orderId, UUID returnId, UUID operationId, UUID attemptId,
            SessionPrincipal actor, String key) {
        authorizeCommand(actor, key);
        String fingerprint = VnPayCrypto.sha256("NOT_DISPATCHED|" + orderId + "|" + returnId + "|" + operationId + "|" + attemptId);
        return executeDecision(actor, key, fingerprint,
                () -> results.cancelUndispatchedRefund(orderId, returnId, operationId, attemptId, actor, key, fingerprint));
    }

    private void authorizeCommand(SessionPrincipal actor, String key) {
        authorization.requirePermission(actor, PermissionCode.PAYMENT_RECONCILE);
        if (key == null || key.isBlank() || key.length() > 128) {
            throw new InvalidRequestException("INVALID_RECONCILIATION_KEY", "An idempotency key of at most 128 characters is required.");
        }
    }

    private Resolution executeDecision(SessionPrincipal actor, String key, String fingerprint, Supplier<Resolution> action) {
        checkReplay(cases.findDecision(actor.publicId(), key), fingerprint);
        return transactions.execute(status -> {
            accounts.findByPublicIdForUpdate(actor.publicId()).orElseThrow();
            authorization.requirePermission(actor, PermissionCode.PAYMENT_RECONCILE);
            return action.get();
        });
    }

    private static Evidence validate(Evidence evidence) {
        if (evidence == null || evidence.outcome() == null
                || evidence.merchantCode() == null || !evidence.merchantCode().matches("[A-Za-z0-9]{1,32}")
                || evidence.captureReference() == null || !evidence.captureReference().matches("[A-Za-z0-9._-]{1,64}")
                || evidence.merchantRequestReference() == null || !evidence.merchantRequestReference().matches("[0-9a-f]{32}")
                || evidence.reversalType() == null || evidence.amountVnd() <= 0
                || evidence.settlementReference() == null || !evidence.settlementReference().matches("[A-Za-z0-9._/-]{1,128}")
                || evidence.evidenceHash() == null || !evidence.evidenceHash().matches("[0-9A-Fa-f]{64}")
                || (evidence.outcome() == Outcome.SUCCEEDED && (!evidence.settlementReference().matches("[0-9]{1,32}")
                    || evidence.settlementReference().matches("0+")))) {
            throw new InvalidRequestException("INVALID_REFUND_RECONCILIATION_EVIDENCE", "Valid provider settlement evidence is required.");
        }
        return new Evidence(evidence.outcome(), evidence.merchantCode(), evidence.captureReference(), evidence.merchantRequestReference(),
                evidence.reversalType(), evidence.amountVnd(), evidence.settlementReference(), evidence.evidenceHash().toLowerCase(Locale.ROOT));
    }

    static void checkReplay(RefundCaseStore.Decision decision, String fingerprint) {
        if (decision != null && !decision.fingerprint().equals(fingerprint)) {
            throw new BusinessConflictException("IDEMPOTENCY_KEY_CONFLICT", "The key already belongs to another reconciliation command.");
        }
    }
}
