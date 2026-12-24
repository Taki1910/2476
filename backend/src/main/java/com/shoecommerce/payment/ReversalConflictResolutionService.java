package com.shoecommerce.payment;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.shoecommerce.audit.AuditWriter;
import com.shoecommerce.notification.NotificationIntents;
import com.shoecommerce.branch.LocationRepository;
import com.shoecommerce.fulfillment.PickupFulfillmentRepository;
import com.shoecommerce.identity.AuthorizationPolicy;
import com.shoecommerce.identity.PermissionCode;
import com.shoecommerce.identity.SessionPrincipal;
import com.shoecommerce.identity.UserAccountRepository;
import com.shoecommerce.order.CustomerOrderRepository;
import com.shoecommerce.order.OrderPaidComponents;
import com.shoecommerce.order.OrderPaidComponents.PaidComponentKey;
import com.shoecommerce.payment.ReversalConflictStore.Proof;
import com.shoecommerce.platform.api.BusinessConflictException;
import com.shoecommerce.platform.api.InvalidRequestException;
import com.shoecommerce.platform.api.ResourceNotFoundException;

@Service
public class ReversalConflictResolutionService {
    public record Review(List<AttemptView> attempts, List<EvidenceView> evidence, List<EvidenceView> openConflicts) { }
    public record AttemptView(UUID attemptId, UUID operationId, UUID returnId, String kind, int generation,
            String status, String effectiveStatus, String amount, boolean dispatchClaimed, boolean canCancelUndispatched) { }
    public record EvidenceView(UUID attemptId, String outcome, String providerReference, String evidenceHash) {
        private static EvidenceView from(Proof proof) {
            return new EvidenceView(proof.attemptId(), proof.outcome(), proof.number(), proof.hash());
        }
    }
    private final AuthorizationPolicy authorization;
    private final UserAccountRepository accounts;
    private final CustomerOrderRepository orders;
    private final PickupFulfillmentRepository fulfillments;
    private final PaymentRepository payments;
    private final PaymentAttemptRepository captures;
    private final VoidOperationRepository operations;
    private final VoidAttemptRepository attempts;
    private final VoidAllocationRepository allocations;
    private final RefundCaseStore returns;
    private final ReversalConflictStore store;
    private final OrderPaidComponents paidComponents;
    private final LocationRepository locations;
    private final AuditWriter audit;
    private final NotificationIntents intents;
    private final Clock clock;

    ReversalConflictResolutionService(AuthorizationPolicy authorization, UserAccountRepository accounts,
            CustomerOrderRepository orders, PickupFulfillmentRepository fulfillments, PaymentRepository payments,
            PaymentAttemptRepository captures, VoidOperationRepository operations, VoidAttemptRepository attempts,
            VoidAllocationRepository allocations, RefundCaseStore returns, ReversalConflictStore store,
            OrderPaidComponents paidComponents, LocationRepository locations, AuditWriter audit, Clock clock,
            NotificationIntents intents) {
        this.authorization = authorization;
        this.accounts = accounts;
        this.orders = orders;
        this.fulfillments = fulfillments;
        this.payments = payments;
        this.captures = captures;
        this.operations = operations;
        this.attempts = attempts;
        this.allocations = allocations;
        this.returns = returns;
        this.store = store;
        this.paidComponents = paidComponents;
        this.locations = locations;
        this.audit = audit;
        this.intents = intents;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public Review review(SessionPrincipal actor, UUID orderId) {
        authorization.requirePermission(actor, PermissionCode.PAYMENT_RECONCILE);
        var order = orders.findByPublicId(orderId).orElseThrow(ReversalConflictResolutionService::missing);
        authorization.requireLocationAccess(actor, order.paymentFacts().locationId());
        var payment = payments.findByOrderId(orderId).orElse(null);
        if (payment == null) return new Review(List.of(), List.of(), List.of());
        var orderOperations = operations.findByOrderPublicIdOrderById(orderId);
        var orderAttempts = orderOperations.isEmpty() ? List.<VoidAttempt>of() : attempts.findByOperationInOrderById(orderOperations);
        var open = store.openConflicts(payment.publicId());
        var views = orderAttempts.stream().map(attempt -> {
            var operation = attempt.operation();
            var decision = store.latestDecision(payment.publicId(), attempt.publicId());
            boolean cancellable = open.isEmpty() && operation.processing() && attempt.provablyUndispatchedRefund()
                    && !clock.instant().isBefore(attempt.createdAt().plus(RefundReconciliationService.GRACE_WINDOW));
            return new AttemptView(attempt.publicId(), operation.publicId(), operation.returnRequestPublicId(), operation.kind().name(),
                    attempt.generation(), attempt.status(), decision == null ? attempt.status() : decision.outcome(),
                    attempt.amount().toPlainString(), attempt.dispatchClaimed(), cancellable);
        }).toList();
        return new Review(views, store.availableProof(payment.publicId()).stream().map(EvidenceView::from).toList(),
                open.stream().map(EvidenceView::from).toList());
    }

    @Transactional
    public UUID resolve(SessionPrincipal actor, UUID orderId, String rawKey, Map<UUID, String> submittedEvidence) {
        authorization.requirePermission(actor, PermissionCode.PAYMENT_RECONCILE);
        String key = rawKey == null ? "" : rawKey.trim();
        if (orderId == null || key.isEmpty() || key.length() > 128 || submittedEvidence == null) {
            throw new InvalidRequestException("INVALID_REVERSAL_RESOLUTION", "An order, idempotency key and evidence are required.");
        }
        var evidence = normalize(submittedEvidence);
        String fingerprint = VnPayCrypto.sha256(orderId + "|" + evidence);
        accounts.findByPublicIdForUpdate(actor.publicId()).orElseThrow();
        authorization.requirePermission(actor, PermissionCode.PAYMENT_RECONCILE);
        var order = orders.findLockedByPublicId(orderId).orElseThrow(ReversalConflictResolutionService::missing);
        var facts = order.paymentFacts();
        authorization.requireLocationAccess(actor, facts.locationId());
        var replay = store.replay(actor.publicId(), key);
        if (replay != null) {
            if (!fingerprint.equals(replay.fingerprint())) {
                throw new BusinessConflictException("IDEMPOTENCY_KEY_CONFLICT", "The key already belongs to another resolution.");
            }
            return replay.id();
        }

        var fulfillment = fulfillments.findLockedByOrder(order).orElseThrow(ReversalConflictResolutionService::missing);
        var returnStates = new HashMap<UUID, String>();
        for (var operation : operations.findByOrderPublicIdOrderById(orderId)) {
            UUID returnId = operation.returnRequestPublicId();
            if (returnId != null) {
                returnStates.put(returnId, returns.lock(orderId, fulfillment.publicId(), returnId));
                require(returnStates.get(returnId) != null);
            }
        }
        var payment = payments.findLockedByOrderId(orderId).orElseThrow(ReversalConflictResolutionService::missing);
        UUID paymentId = payment.publicId();
        var conflicts = store.openConflicts(paymentId);
        if (conflicts.isEmpty()) {
            throw new BusinessConflictException("REVERSAL_CONFLICT_NOT_OPEN", "This payment has no open reversal conflicts.");
        }
        var capture = captures.findByPaymentAndStatus(payment, PaymentAttempt.Status.SUCCEEDED)
                .orElseThrow(ReversalConflictResolutionService::incomplete);
        require("VNPAY".equals(capture.provider()));
        VoidService.validateCapture(facts, capture);
        var paymentOperations = operations.findLockedByPaymentOrderById(payment);
        require(!paymentOperations.isEmpty());
        var paymentAttempts = attempts.findLockedByOperationInOrderById(paymentOperations);
        conflicts = conflicts.stream().map(conflict -> attribute(paymentId, capture, conflict)).toList();
        var affected = affectedOperations(paymentAttempts, conflicts);
        var changes = plan(paymentId, paymentAttempts, affected, conflicts, evidence);
        var basis = VoidAttempt.CalculationVersion.SNAPSHOT_V2;
        if (changes.stream().anyMatch(change -> change.attempt().calculationVersion() != VoidAttempt.CalculationVersion.SNAPSHOT_V2)) {
            require(paymentOperations.size() == 1 && changes.stream().allMatch(change -> change.attempt().operation().kind() == VoidOperation.Kind.VOID
                    && change.attempt().calculationVersion() == changes.getFirst().attempt().calculationVersion()));
            basis = changes.getFirst().attempt().calculationVersion();
        }
        var componentLimits = VoidService.expectedComponents(facts, basis, paidComponents);
        Map<VoidOperation, Boolean> outcomes = validateAccounting(paymentId, capture.amount(), componentLimits, returnStates, changes);

        var location = locations.findByPublicId(facts.locationId()).orElseThrow();
        UUID resolution = UUID.randomUUID();
        Instant now = clock.instant();
        store.start(resolution, paymentId, actor.publicId(), key, fingerprint, now);
        changes.stream().filter(change -> change.proof().succeeded())
                .sorted(java.util.Comparator.comparing(change -> change.proof().number())).forEach(this::bindNumber);
        for (var change : changes) apply(resolution, change, now);
        outcomes.forEach((operation, succeeded) -> {
            boolean newlySettled = succeeded && !"SUCCEEDED".equals(operation.status());
            operation.resolveConflict(succeeded, now);
            UUID returnId = operation.returnRequestPublicId();
            if (succeeded && "INSPECTED".equals(returnStates.get(returnId))) returns.complete(returnId, actor.publicId(), now);
            if (newlySettled) intents.record(orderId, "REFUND_COMPLETED", operation.publicId());
        });
        store.close(paymentId, actor.publicId(), now, conflicts.size());
        audit.append(actor, "REVERSAL_CONFLICT_RESOLVED", "PAYMENT", paymentId, location.branchId(), location.id(),
                Map.of("resolutionId", resolution, "orderId", orderId, "affectedAttempts", changes.size()));
        return resolution;
    }

    private Proof attribute(UUID paymentId, PaymentAttempt capture, Proof conflict) {
        if (conflict.attemptId() != null) return conflict;
        var detached = store.detached(paymentId, conflict.hash());
        require(detached != null && detached.captureReference().equals(capture.merchantTransactionReference()));
        var match = returns.matchReversal(paymentId, detached);
        require(match != null);
        return new Proof(match.attemptId(), conflict.outcome(), conflict.number(), conflict.hash());
    }

    private static List<VoidOperation> affectedOperations(List<VoidAttempt> attempts, List<Proof> conflicts) {
        var conflictingIds = conflicts.stream().map(Proof::attemptId).collect(java.util.stream.Collectors.toSet());
        require(attempts.stream().map(VoidAttempt::publicId).collect(java.util.stream.Collectors.toSet()).containsAll(conflictingIds));
        return attempts.stream().filter(attempt -> attempt.reconcilable() || conflictingIds.contains(attempt.publicId()))
                .map(VoidAttempt::operation).distinct().toList();
    }

    private List<Change> plan(UUID payment, List<VoidAttempt> paymentAttempts, List<VoidOperation> affected,
            List<Proof> conflicts, Map<UUID, String> evidence) {
        var used = new ArrayList<UUID>();
        var changes = new ArrayList<Change>();
        for (var attempt : paymentAttempts) {
            if (!affected.contains(attempt.operation())) continue;
            UUID attemptId = attempt.publicId();
            String hash = evidence.get(attemptId);
            var priorDecision = returns.latestDecision(attemptId);
            boolean provenUndispatched = attempt.provablyUndispatchedRefund()
                    || (priorDecision != null && priorDecision.source() == RefundReconciliationService.Source.NOT_DISPATCHED)
                    || store.recordedUndispatched(payment, attemptId);
            Proof proof;
            if (provenUndispatched) {
                require(hash == null && !attempt.dispatchClaimed());
                proof = new Proof(attemptId, "DEFINITIVE_FAILED", null, null);
            } else {
                require(hash != null && (attempt.dispatchClaimed()
                        || (!attempt.reconcilable() && attempt.operation().kind() == VoidOperation.Kind.VOID)));
                proof = store.proof(payment, attemptId, hash);
                if (proof == null) proof = conflicts.stream().filter(open -> attemptId.equals(open.attemptId()) && hash.equals(open.hash()))
                        .findFirst().orElse(null);
                require(proof != null && (!proof.succeeded() || (proof.number() != null && proof.number().matches("[0-9]{1,32}")
                        && !proof.number().matches("0+"))));
                used.add(attemptId);
            }
            Proof selected = proof;
            require(conflicts.stream().filter(open -> attemptId.equals(open.attemptId())).allMatch(selected::agrees));
            boolean pending = attempt.reconcilable();
            require(!pending || !proof.succeeded() || attempt.providerTransactionNo() == null
                    || attempt.providerTransactionNo().equals(proof.number()));
            int previous = ("SUCCEEDED".equals(attempt.status()) ? 1 : 0) + store.corrections(payment, attemptId);
            require(previous >= 0 && previous <= 1 && (!pending || previous == 0));
            if (proof.succeeded() && previous == 1) {
                var number = store.correctedNumber(payment, attemptId);
                require(Objects.equals(proof.number(), number == null ? attempt.providerTransactionNo() : number));
            }
            int correction = pending ? 0 : (proof.succeeded() ? 1 : 0) - previous;
            var reserved = allocations.findLockedByAttempt(attempt);
            String allocationStatus = pending ? "ACTIVE" : "SUCCEEDED".equals(attempt.status()) ? "SUCCEEDED" : "RELEASED";
            require(!reserved.isEmpty() && reserved.stream().allMatch(allocation -> allocationStatus.equals(allocation.status())));
            changes.add(new Change(attempt, proof, reserved, correction));
        }
        require(used.size() == evidence.size());
        return changes;
    }

    private Map<VoidOperation, Boolean> validateAccounting(UUID payment, BigDecimal captured,
            Map<PaidComponentKey, BigDecimal> componentLimits, Map<UUID, String> returnStates, List<Change> changes) {
        var paid = new LinkedHashMap<VoidOperation, BigDecimal>();
        var projected = store.consumedCapacity(payment);
        for (var change : changes) {
            var operation = change.attempt().operation();
            var amount = change.reserved().stream().map(VoidAllocation::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
            require(amount.compareTo(operation.requestedAmount()) == 0 && amount.compareTo(change.attempt().amount()) == 0);
            if (operation.kind() == VoidOperation.Kind.REFUND) {
                require(RefundCaseStore.matches(returns.approvedShares(operation.returnRequestPublicId()), change.reserved()));
            } else {
                long distinct = change.reserved().stream().map(VoidAllocation::componentKey).distinct().count();
                require(distinct == componentLimits.size() && change.reserved().size() == distinct
                        && change.reserved().stream().allMatch(allocation -> allocation.amount().compareTo(
                            componentLimits.getOrDefault(allocation.componentKey(), BigDecimal.ZERO)) == 0));
            }
            paid.merge(operation, change.proof().succeeded() ? amount : BigDecimal.ZERO, BigDecimal::add);
            int sign = change.attempt().reconcilable() && !change.proof().succeeded() ? -1 : change.correction();
            if (sign != 0) {
                change.reserved().forEach(allocation -> projected.merge(allocation.componentKey(),
                        allocation.amount().multiply(BigDecimal.valueOf(sign)), BigDecimal::add));
            }
        }
        var paymentAfter = projected.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        require(paymentAfter.signum() >= 0 && paymentAfter.compareTo(captured) <= 0);
        projected.forEach((key, after) -> require(after.signum() >= 0
                && after.compareTo(componentLimits.getOrDefault(key, BigDecimal.ZERO)) <= 0));
        var outcomes = new LinkedHashMap<VoidOperation, Boolean>();
        paid.forEach((operation, amount) -> {
            boolean succeeded = amount.compareTo(operation.requestedAmount()) == 0;
            require(succeeded || (amount.signum() == 0 && !"SUCCEEDED".equals(operation.status())));
            if (operation.kind() == VoidOperation.Kind.REFUND) {
                String state = returnStates.get(operation.returnRequestPublicId());
                require("INSPECTED".equals(state) || ("CLOSED".equals(state) && succeeded && "SUCCEEDED".equals(operation.status())));
            }
            outcomes.put(operation, succeeded);
        });
        return outcomes;
    }

    private void bindNumber(Change change) {
        String number = change.proof().number();
        UUID attemptId = change.attempt().publicId();
        require(!store.numberBelongsElsewhere(number, attemptId)
                && !attempts.existsByProviderTransactionNoAndPublicIdNot(number, attemptId));
        store.bindNumber(number, attemptId);
    }

    private void apply(UUID resolution, Change change, Instant now) {
        var attempt = change.attempt();
        var proof = change.proof();
        store.record(resolution, attempt.publicId(), proof, change.correction());
        if (!attempt.reconcilable()) return;
        if (proof.hash() == null) attempt.cancelUndispatchedRefund(now);
        else attempt.resolveClaimedConflict(proof.succeeded(), proof.number(), now);
        for (var allocation : change.reserved()) {
            if (proof.succeeded()) allocation.succeed(now);
            else allocation.release(now);
        }
    }

    private static Map<UUID, String> normalize(Map<UUID, String> evidence) {
        var sorted = new TreeMap<UUID, String>();
        evidence.forEach((attemptId, hash) -> {
            if (attemptId == null || hash == null || !hash.matches("[0-9A-Fa-f]{64}")) {
                throw new InvalidRequestException("INVALID_REVERSAL_RESOLUTION", "Every selected evidence hash must identify a refund attempt.");
            }
            sorted.put(attemptId, hash.toLowerCase(Locale.ROOT));
        });
        return sorted;
    }

    private static void require(boolean condition) { if (!condition) throw incomplete(); }

    private static BusinessConflictException incomplete() {
        return new BusinessConflictException("REVERSAL_RESOLUTION_INCOMPLETE", "The verified evidence cannot settle all affected reversals safely.");
    }

    private static ResourceNotFoundException missing() {
        return new ResourceNotFoundException("REVERSAL_NOT_FOUND", "No reversal payment was found for this order.");
    }

    private record Change(VoidAttempt attempt, Proof proof, List<VoidAllocation> reserved, int correction) { }
}
