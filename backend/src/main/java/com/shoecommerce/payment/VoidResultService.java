package com.shoecommerce.payment;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.shoecommerce.audit.AuditWriter;
import com.shoecommerce.notification.NotificationIntents;
import com.shoecommerce.branch.Location;
import com.shoecommerce.branch.LocationRepository;
import com.shoecommerce.fulfillment.PickupFulfillmentRepository;
import com.shoecommerce.identity.AuthorizationPolicy;
import com.shoecommerce.identity.SessionPrincipal;
import com.shoecommerce.order.CustomerOrder;
import com.shoecommerce.order.CustomerOrderRepository;
import com.shoecommerce.order.OrderPaidComponents;
import com.shoecommerce.platform.api.BusinessConflictException;
import com.shoecommerce.platform.api.ResourceNotFoundException;

@Service
class VoidResultService {
    private final CustomerOrderRepository orders;
    private final PaymentRepository payments;
    private final VoidOperationRepository operations;
    private final VoidAttemptRepository attempts;
    private final VoidAllocationRepository allocations;
    private final LocationRepository locations;
    private final AuditWriter audit;
    private final NotificationIntents intents;
    private final Clock clock;
    private final OrderPaidComponents paidComponents;
    private final PickupFulfillmentRepository fulfillments;
    private final RefundCaseStore refundCases;
    private final ReversalConflictStore conflicts;
    private final PaymentAttemptRepository captures;
    private final AuthorizationPolicy authorization;
    private final String merchantCode;

    VoidResultService(CustomerOrderRepository orders, PaymentRepository payments,
            VoidOperationRepository operations, VoidAttemptRepository attempts,
            VoidAllocationRepository allocations, LocationRepository locations,
            AuditWriter audit, Clock clock, OrderPaidComponents paidComponents,
            PickupFulfillmentRepository fulfillments, RefundCaseStore refundCases, ReversalConflictStore conflicts, PaymentAttemptRepository captures,
            AuthorizationPolicy authorization, NotificationIntents intents, @Value("${payment.vnpay.tmn-code:}") String merchantCode) {
        this.orders = orders; this.payments = payments; this.operations = operations; this.attempts = attempts;
        this.allocations = allocations; this.locations = locations; this.audit = audit; this.clock = clock;
        this.paidComponents = paidComponents;
        this.fulfillments = fulfillments;
        this.refundCases = refundCases;
        this.conflicts = conflicts;
        this.captures = captures;
        this.authorization = authorization;
        this.intents = intents;
        this.merchantCode = merchantCode.trim();
    }

    @Transactional
    public void record(UUID attemptId, VoidProvider.Result result) {
        VoidAttempt attempt = attempts.findLockedByPublicId(attemptId).orElseThrow();
        if (attempt.operation().kind() != VoidOperation.Kind.VOID) {
            throw new IllegalStateException("Refund must record against its return scope");
        }
        if (result.providerTransactionNo() != null && conflicts.numberBelongsElsewhere(result.providerTransactionNo(), attemptId)) {
            attempt.record(new VoidProvider.Result(VoidProvider.Outcome.REVIEW_REQUIRED, result.responseId(),
                    result.responseCode(), result.transactionStatus(), null, result.evidenceHash()));
        } else {
            attempt.record(result);
        }
    }

    @Transactional
    public VoidService.VoidView apply(UUID orderId, UUID operationId, UUID attemptId) {
        return applyResult(lock(orderId, null, operationId, attemptId));
    }

    @Transactional
    public VoidService.VoidView applyRefund(UUID orderId, UUID returnId, UUID operationId, UUID attemptId) {
        return applyResult(lock(orderId, returnId, operationId, attemptId));
    }

    @Transactional
    public boolean claimVoid(UUID orderId, UUID operationId, UUID attemptId) {
        var scope = lock(orderId, null, operationId, attemptId);
        if (!canDispatch(scope)) return false;
        requireActive(allocations.findLockedByAttempt(scope.attempt()));
        return scope.attempt().claimDispatch(clock.instant());
    }

    @Transactional
    public VoidProvider.Request claimRefund(UUID orderId, UUID returnId, UUID operationId, UUID attemptId) {
        var scope = lock(orderId, returnId, operationId, attemptId);
        if (!scope.attempt().provablyUndispatchedRefund() || !canDispatch(scope)
                || !"INSPECTED".equals(scope.returnStatus())) return null;
        var capture = verifyRefund(scope, allocations.findLockedByAttempt(scope.attempt()));
        if (capture.providerTransactionNo() == null || capture.providerTransactionNo().isBlank()
                || capture.providerPaidAt() == null) {
            throw new IllegalStateException("Refund dispatch has no capture evidence");
        }
        var attempt = scope.attempt();
        if (!merchantCode.matches("[A-Za-z0-9]{1,32}")) {
            throw new BusinessConflictException("VNPAY_CONFIG_MISSING", "VNPAY reversal is not configured.");
        }
        if (!attempt.claimRefundDispatch(merchantCode, clock.instant())) return null;
        return new VoidProvider.Request(attempt.merchantRequestReference(), capture.merchantTransactionReference(),
                capture.providerTransactionNo(), capture.providerPaidAt(), attempt.amount().longValueExact(),
                attempt.createdAt(), VoidOperation.Kind.REFUND, attempt.reversalType());
    }

    @Transactional
    public void recordRefund(UUID orderId, UUID returnId, UUID operationId, UUID attemptId, VoidProvider.Result result) {
        var scope = lock(orderId, returnId, operationId, attemptId);
        var attempt = scope.attempt();
        if (!attempt.dispatchClaimed()) throw new IllegalStateException("Refund evidence has no dispatch claim");
        VoidProvider.Result prior = attempt.recordedResult();
        RefundCaseStore.Decision manual = attempt.reconcilable() ? null : refundCases.latestDecision(attemptId);
        String providerNumber = result.providerTransactionNo();
        boolean otherAttemptOwnsNumber = providerNumber != null
                && (conflicts.numberBelongsElsewhere(providerNumber, attemptId)
                    || attempts.existsByProviderTransactionNoAndPublicIdNot(providerNumber, attemptId));
        if (hasDefinitiveEvidence(result) && (result.outcome() != VoidProvider.Outcome.SUCCEEDED || providerNumber != null)) {
            conflicts.recordOutbound(attemptId, result, clock.instant());
        }
        if (otherAttemptOwnsNumber && hasDefinitiveEvidence(result)) {
            refundCases.recordConflict(scope.payment().publicId(), attemptId, result, clock.instant());
        } else if (prior == null && "CREATED".equals(attempt.status())) {
            if (otherAttemptOwnsNumber) {
                attempt.record(new VoidProvider.Result(VoidProvider.Outcome.REVIEW_REQUIRED, result.responseId(),
                        result.responseCode(), result.transactionStatus(), null, result.evidenceHash()));
                return;
            }
            attempt.record(result);
        } else if (conflictsWithEffectiveOutcome(scope, manual, prior, result)) {
            refundCases.recordConflict(scope.payment().publicId(), attemptId, result, clock.instant());
        }
    }

    private boolean conflictsWithEffectiveOutcome(ReversalScope scope, RefundCaseStore.Decision manual,
            VoidProvider.Result prior, VoidProvider.Result incoming) {
        if (!hasDefinitiveEvidence(incoming)) return false;
        UUID payment = scope.payment().publicId();
        var attempt = scope.attempt();
        var decision = conflicts.latestDecision(payment, attempt.publicId());
        if (decision != null) {
            return !agrees(RefundReconciliationService.Outcome.valueOf(decision.outcome()), decision.number(), incoming);
        }
        return manual != null ? conflictsWithDecision(manual, incoming) : isConflicting(prior, incoming);
    }

    RefundReconciliationService.Resolution reconcileRefund(UUID orderId, UUID returnId, UUID operationId, UUID attemptId,
            SessionPrincipal actor, String key, String fingerprint, RefundReconciliationService.Evidence evidence) {
        var scope = lock(orderId, returnId, operationId, attemptId);
        authorization.requireLocationAccess(actor, scope.facts().locationId());
        var decision = refundCases.findDecision(actor.publicId(), key);
        RefundReconciliationService.checkReplay(decision, fingerprint);
        if (decision != null) {
            return decision.resolution();
        }
        if (payments.countOpenReversalConflicts(scope.payment().publicId()) > 0) {
            throw new BusinessConflictException("REVERSAL_RECONCILIATION_REQUIRED", "This payment has conflicting reversal evidence.");
        }

        var attempt = scope.attempt();
        if (!scope.latest() || !attempt.reconcilable() || !"INSPECTED".equals(scope.returnStatus())) {
            throw new BusinessConflictException("REFUND_ALREADY_RESOLVED", "Only the latest unresolved refund can be reconciled here.");
        }
        var capture = captures.findByPaymentAndStatus(scope.payment(), PaymentAttempt.Status.SUCCEEDED).orElseThrow();
        if (!evidence.merchantCode().equals(attempt.dispatchMerchantCode())
                || !attempt.merchantRequestReference().equals(evidence.merchantRequestReference())
                || !capture.merchantTransactionReference().equals(evidence.captureReference())
                || attempt.reversalType() != evidence.reversalType()
                || attempt.amount().compareTo(BigDecimal.valueOf(evidence.amountVnd())) != 0) {
            throw new BusinessConflictException("REFUND_EVIDENCE_MISMATCH", "The evidence refers to another provider request.");
        }
        boolean succeeded = evidence.outcome() == RefundReconciliationService.Outcome.SUCCEEDED;
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        if (attempt.hasPendingResult()) {
            var providerResult = attempt.recordedResult();
            applyResult(scope);
            if (!attempt.reconcilable()) {
                if (!agrees(evidence.outcome(), evidence.settlementReference(), providerResult)) return null;
                return recordDecision(actor, scope, key, fingerprint, evidence, now);
            }
        } else if (attempt.created()) {
            requireGraceElapsed(attempt, now);
        }
        if (succeeded && (!attempt.dispatchClaimed()
                || (attempt.providerTransactionNo() != null && !attempt.providerTransactionNo().equals(evidence.settlementReference()))
                || conflicts.numberBelongsElsewhere(evidence.settlementReference(), attemptId)
                || attempts.existsByProviderTransactionNoAndPublicIdNot(evidence.settlementReference(), attemptId))) {
            throw new BusinessConflictException("REFUND_SETTLEMENT_CONFLICT", "The settlement reference does not belong to this reversal.");
        }

        var reserved = allocations.findLockedByAttempt(attempt);
        verifyRefund(scope, reserved);
        attempt.reconcile(succeeded, evidence.settlementReference(), now);
        scope.operation().reconcile(succeeded, now);
        if (succeeded) {
            reserved.forEach(allocation -> allocation.succeed(now));
            refundCases.complete(returnId, actor.publicId(), now);
            intents.record(scope.facts().orderId(), "REFUND_COMPLETED", scope.operation().publicId());
        } else {
            reserved.forEach(allocation -> allocation.release(now));
        }
        return recordDecision(actor, scope, key, fingerprint, evidence, now);
    }

    RefundReconciliationService.Resolution cancelUndispatchedRefund(UUID orderId, UUID returnId, UUID operationId,
            UUID attemptId, SessionPrincipal actor, String key, String fingerprint) {
        var scope = lock(orderId, returnId, operationId, attemptId);
        authorization.requireLocationAccess(actor, scope.facts().locationId());
        var decision = refundCases.findDecision(actor.publicId(), key);
        RefundReconciliationService.checkReplay(decision, fingerprint);
        if (decision != null) return decision.resolution();

        var attempt = scope.attempt();
        if (!scope.latest() || !scope.operation().processing() || !"INSPECTED".equals(scope.returnStatus())
                || !attempt.provablyUndispatchedRefund()) {
            throw new BusinessConflictException("REFUND_DISPATCH_UNCERTAIN", "This refund cannot be proven undispatched.");
        }
        if (payments.countOpenReversalConflicts(scope.payment().publicId()) > 0) {
            throw new BusinessConflictException("REVERSAL_RECONCILIATION_REQUIRED", "This payment has conflicting reversal evidence.");
        }
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        requireGraceElapsed(attempt, now);
        var reserved = allocations.findLockedByAttempt(attempt);
        verifyRefund(scope, reserved);
        attempt.cancelUndispatchedRefund(now);
        scope.operation().reconcile(false, now);
        reserved.forEach(allocation -> allocation.release(now));

        refundCases.recordUndispatchedDecision(actor.publicId(), attempt, key, fingerprint, now);
        var location = locations.findByPublicId(scope.facts().locationId()).orElseThrow();
        audit.append(actor, "REFUND_RECONCILED_NOT_DISPATCHED", "PAYMENT_VOID_OPERATION", operationId,
                location.branchId(), location.id(), Map.of("attemptId", attemptId, "returnId", returnId, "amount", attempt.amount()));
        return new RefundReconciliationService.Resolution(attemptId, RefundReconciliationService.Outcome.DEFINITIVE_FAILED,
                now, RefundReconciliationService.Source.NOT_DISPATCHED);
    }

    private static void requireGraceElapsed(VoidAttempt attempt, Instant now) {
        if (now.isBefore(attempt.createdAt().plus(RefundReconciliationService.GRACE_WINDOW))) {
            throw new BusinessConflictException("REFUND_RECONCILE_TOO_EARLY",
                    "The refund attempt is still within the reconciliation grace window.");
        }
    }

    private RefundReconciliationService.Resolution recordDecision(SessionPrincipal actor, ReversalScope scope, String key,
            String fingerprint, RefundReconciliationService.Evidence evidence, Instant now) {
        UUID attemptId = scope.attempt().publicId();
        refundCases.recordDecision(actor.publicId(), attemptId, key, fingerprint, evidence, now);
        var location = locations.findByPublicId(scope.facts().locationId()).orElseThrow();
        String action = evidence.outcome() == RefundReconciliationService.Outcome.SUCCEEDED
                ? "REFUND_RECONCILED_SUCCEEDED" : "REFUND_RECONCILED_FAILED";
        audit.append(actor, action, "PAYMENT_VOID_OPERATION", scope.operation().publicId(),
                location.branchId(), location.id(), Map.of("attemptId", attemptId, "returnId",
                        scope.operation().returnRequestPublicId(), "settlementReference", evidence.settlementReference(),
                        "evidenceHash", evidence.evidenceHash(), "amount", scope.attempt().amount()));
        return new RefundReconciliationService.Resolution(attemptId, evidence.outcome(), now,
                RefundReconciliationService.Source.PROVIDER_EVIDENCE);
    }

    private static boolean conflictsWithDecision(RefundCaseStore.Decision decision, VoidProvider.Result incoming) {
        return hasDefinitiveEvidence(incoming) && !agrees(decision.outcome(), decision.settlementReference(), incoming);
    }

    private static boolean agrees(RefundReconciliationService.Outcome outcome, String settlementReference, VoidProvider.Result incoming) {
        return outcome.name().equals(incoming.outcome().name())
                && (outcome != RefundReconciliationService.Outcome.SUCCEEDED
                    || Objects.equals(settlementReference, incoming.providerTransactionNo()));
    }

    private static boolean isConflicting(VoidProvider.Result prior, VoidProvider.Result incoming) {
        return hasDefinitiveEvidence(incoming) && (prior == null || prior.outcome() != incoming.outcome()
                || (incoming.outcome() == VoidProvider.Outcome.SUCCEEDED
                    && !Objects.equals(prior.providerTransactionNo(), incoming.providerTransactionNo())));
    }

    private static boolean hasDefinitiveEvidence(VoidProvider.Result result) {
        return result.evidenceHash() != null && result.evidenceHash().length() == 64
                && (result.outcome() == VoidProvider.Outcome.SUCCEEDED
                    || result.outcome() == VoidProvider.Outcome.DEFINITIVE_FAILED);
    }

    private boolean canDispatch(ReversalScope scope) {
        return scope.operation().processing() && scope.latest() && "CREATED".equals(scope.attempt().status())
                && !scope.attempt().dispatchClaimed() && !scope.attempt().hasPendingResult()
                && payments.countOpenReversalConflicts(scope.payment().publicId()) == 0;
    }

    private ReversalScope lock(UUID orderId, UUID returnId, UUID operationId, UUID attemptId) {
        CustomerOrder order = orders.findLockedByPublicId(orderId).orElseThrow(VoidResultService::reversalNotFound);
        String returnStatus = null;
        if (returnId != null) {
            var fulfillment = fulfillments.findLockedByOrder(order).orElseThrow(VoidResultService::reversalNotFound);
            returnStatus = refundCases.lock(orderId, fulfillment.publicId(), returnId);
            if (returnStatus == null) throw reversalNotFound();
        }
        Payment payment = payments.findLockedByOrderId(orderId).orElseThrow(VoidResultService::reversalNotFound);
        VoidOperation operation = operations.findLockedByPublicIdAndOrderPublicId(operationId, orderId)
                .orElseThrow(VoidResultService::reversalNotFound);
        var expectedKind = returnId == null ? VoidOperation.Kind.VOID : VoidOperation.Kind.REFUND;
        if (operation.payment() != payment || operation.kind() != expectedKind
                || !Objects.equals(returnId, operation.returnRequestPublicId())) {
            throw reversalNotFound();
        }
        VoidAttempt attempt = attempts.findLockedByPublicIdAndOperation(attemptId, operation)
                .orElseThrow(VoidResultService::reversalNotFound);
        var latest = attempts.findFirstByOperationOrderByGenerationDesc(operation).orElseThrow();
        return new ReversalScope(order.paymentFacts(), payment, operation, attempt, latest, returnStatus);
    }

    private static ResourceNotFoundException reversalNotFound() {
        return new ResourceNotFoundException("REVERSAL_NOT_FOUND", "Reversal not found for this order and return.");
    }

    private VoidService.VoidView applyResult(ReversalScope scope) {
        VoidOperation operation = scope.operation();
        VoidAttempt attempt = scope.attempt();
        if (!attempt.hasPendingResult()) {
            VoidAttempt latest = scope.latestAttempt();
            return VoidService.view(operation, latest, allocations.findAllByAttempt(latest));
        }
        if (!operation.processing() || !scope.latest()) throw new IllegalStateException("Reversal attempt is not processing");
        List<VoidAllocation> reserved = allocations.findLockedByAttempt(attempt);
        if (payments.countOpenReversalConflicts(scope.payment().publicId()) > 0) {
            return VoidService.view(operation, attempt, reserved);
        }
        var facts = scope.facts();
        boolean refund = operation.kind() == VoidOperation.Kind.REFUND;
        if (refund) {
            if (!attempt.dispatchClaimed() || !"INSPECTED".equals(scope.returnStatus())) {
                throw new IllegalStateException("Refund is not eligible to apply");
            }
            verifyRefund(scope, reserved);
        } else {
            verifyVoid(facts, operation, attempt, reserved);
        }
        Instant now = clock.instant();
        VoidProvider.Result result = attempt.recordedResult();
        attempt.applyRecorded(now);
        switch (result.outcome()) {
            case SUCCEEDED -> {
                reserved.forEach(allocation -> allocation.succeed(now));
                operation.succeed(now);
                if (refund) refundCases.complete(operation.returnRequestPublicId(), operation.actorAccountPublicId(), now);
                intents.record(facts.orderId(), "REFUND_COMPLETED", operation.publicId());
            }
            case DEFINITIVE_FAILED -> { reserved.forEach(allocation -> allocation.release(now)); operation.fail(now); }
            case UNKNOWN -> operation.unknown(now);
            case REVIEW_REQUIRED -> operation.requireReview(now);
        }
        Location location = locations.findByPublicId(facts.locationId()).orElseThrow();
        String action = operation.kind().name() + "_" + switch (result.outcome()) {
            case SUCCEEDED -> "SUCCEEDED";
            case DEFINITIVE_FAILED -> "FAILED";
            case UNKNOWN -> "UNKNOWN";
            case REVIEW_REQUIRED -> "REVIEW_REQUIRED";
        };
        audit.appendIntegration("VNPAY", action, "PAYMENT_VOID_OPERATION", operation.publicId(),
                location.branchId(), location.id(), Map.of("orderId", facts.orderId(), "attemptId", attempt.publicId(),
                        "generation", attempt.generation(), "responseCode", safe(result.responseCode()),
                        "transactionStatus", safe(result.transactionStatus()), "amount", attempt.amount()));
        return VoidService.view(operation, attempt, reserved);
    }

    private void verifyVoid(CustomerOrder.PaymentFacts facts, VoidOperation operation, VoidAttempt attempt,
            List<VoidAllocation> reserved) {
        requireActive(reserved);
        var expected = VoidService.expectedComponents(facts, attempt.calculationVersion(), paidComponents);
        BigDecimal allocated = reserved.stream().map(VoidAllocation::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (reserved.size() != expected.size()
                || reserved.stream().map(VoidAllocation::componentKey).distinct().count() != expected.size()
                || reserved.stream().anyMatch(allocation -> !expected.containsKey(allocation.componentKey())
                    || expected.get(allocation.componentKey()).compareTo(allocation.amount()) != 0)
                || allocated.compareTo(attempt.amount()) != 0
                || allocated.compareTo(operation.requestedAmount()) != 0
                || allocated.compareTo(BigDecimal.valueOf(facts.totalAmount())) != 0) {
            throw new IllegalStateException("Void allocations do not cover the complete Order snapshot");
        }
    }

    private PaymentAttempt verifyRefund(ReversalScope scope, List<VoidAllocation> reserved) {
        requireActive(reserved);
        var operation = scope.operation();
        var attempt = scope.attempt();
        var shares = refundCases.approvedShares(operation.returnRequestPublicId());
        BigDecimal sum = reserved.stream().map(VoidAllocation::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (!RefundCaseStore.matches(shares, reserved) || sum.compareTo(attempt.amount()) != 0
                || sum.compareTo(operation.requestedAmount()) != 0) {
            throw new IllegalStateException("Refund allocations differ from the approved return");
        }

        var capture = captures.findByPaymentAndStatus(scope.payment(), PaymentAttempt.Status.SUCCEEDED).orElseThrow();
        VoidService.validateCapture(scope.facts(), capture);
        BigDecimal paymentUsed = allocations.usedPaymentCapacity(scope.payment().publicId());
        if (paymentUsed.signum() < 0 || paymentUsed.compareTo(capture.amount()) > 0) {
            throw new IllegalStateException("Refund exceeds captured payment");
        }
        var expected = VoidService.expectedComponents(scope.facts(), VoidAttempt.CalculationVersion.SNAPSHOT_V2, paidComponents);
        for (var allocation : reserved) {
            var key = allocation.componentKey();
            BigDecimal used = allocations.usedCapacity(key.type().name(), key.publicId());
            if (used.signum() < 0 || used.compareTo(expected.getOrDefault(key, BigDecimal.ZERO)) > 0) {
                throw new IllegalStateException("Refund exceeds captured component");
            }
        }
        return capture;
    }

    private static void requireActive(List<VoidAllocation> reserved) {
        if (reserved.isEmpty() || reserved.stream().anyMatch(allocation -> !"ACTIVE".equals(allocation.status()))) {
            throw new IllegalStateException("Reversal attempt has no active component capacity");
        }
    }

    private record ReversalScope(CustomerOrder.PaymentFacts facts, Payment payment, VoidOperation operation,
            VoidAttempt attempt, VoidAttempt latestAttempt, String returnStatus) {
        boolean latest() { return latestAttempt.publicId().equals(attempt.publicId()); }
    }

    private static String safe(String value) { return value == null ? "" : value; }
}
