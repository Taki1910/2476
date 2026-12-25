package com.shoecommerce.payment;

import static com.shoecommerce.payment.VoidOperation.Kind.VOID;
import static com.shoecommerce.payment.VoidOperation.Kind.REFUND;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.shoecommerce.audit.AuditWriter;
import com.shoecommerce.branch.Location;
import com.shoecommerce.branch.LocationRepository;
import com.shoecommerce.identity.SessionPrincipal;
import com.shoecommerce.order.CustomerOrder;
import com.shoecommerce.order.OrderPaidComponents;
import com.shoecommerce.order.OrderPaidComponents.PaidComponentKey;
import com.shoecommerce.order.OrderPaidComponents.PaidComponentType;
import com.shoecommerce.platform.api.BusinessConflictException;

@Service
public class VoidService {
    private final RefundCaseStore refundCases;
    private final PaymentRepository payments;
    private final PaymentAttemptRepository captureAttempts;
    private final VoidOperationRepository operations;
    private final VoidAttemptRepository attempts;
    private final VoidAllocationRepository allocations;
    private final LocationRepository locations;
    private final AuditWriter audit;
    private final VoidProvider provider;
    private final VoidResultService results;
    private final Clock clock;
    private final OrderPaidComponents paidComponents;

    VoidService(RefundCaseStore refundCases, PaymentRepository payments, PaymentAttemptRepository captureAttempts,
            VoidOperationRepository operations, VoidAttemptRepository attempts,
            VoidAllocationRepository allocations, LocationRepository locations, AuditWriter audit,
            VoidProvider provider, VoidResultService results, Clock clock, OrderPaidComponents paidComponents) {
        this.refundCases = refundCases; this.payments = payments; this.captureAttempts = captureAttempts; this.operations = operations;
        this.attempts = attempts; this.allocations = allocations; this.locations = locations; this.audit = audit;
        this.provider = provider; this.results = results; this.clock = clock;
        this.paidComponents = paidComponents;
    }

    @Transactional
    public Reservation reserve(SessionPrincipal actor, CustomerOrder.PaymentFacts order, String key) {
        Payment payment = payments.findLockedByOrderId(order.orderId())
                .orElseThrow(() -> new BusinessConflictException("PAID_CAPTURE_NOT_FOUND", "Paid capture was not found."));
        VoidOperation scoped = operations.findByActorAccountPublicIdAndIdempotencyKey(actor.publicId(), key).orElse(null);
        if (scoped != null) {
            requireVoidOrder(scoped, order.orderId());
            return lockedReplay(scoped);
        }
        VoidAttempt scopedAttempt = attempts.findByActorAccountPublicIdAndIdempotencyKey(actor.publicId(), key).orElse(null);
        if (scopedAttempt != null) {
            requireVoidOrder(scopedAttempt.operation(), order.orderId());
            return lockedReplay(scopedAttempt.operation());
        }
        VoidOperation existing = operations.findByOrderPublicIdAndOperationKind(order.orderId(), VOID).orElse(null);
        if (existing != null) return lockedReplay(existing);
        requireNoReversalConflict(payment);
        PaymentAttempt capture = captureAttempts.findByPaymentAndStatus(payment, PaymentAttempt.Status.SUCCEEDED)
                .orElseThrow(() -> new BusinessConflictException("PAID_CAPTURE_NOT_FOUND", "Successful capture was not found."));
        BigDecimal amount = BigDecimal.valueOf(order.totalAmount());
        validateCapture(order, capture);
        var components = expectedComponents(order, VoidAttempt.CalculationVersion.SNAPSHOT_V2, paidComponents);
        requireCapacity(components);
        requireProviderPreconditions(capture);
        var now = clock.instant();
        VoidOperation operation = operations.save(VoidOperation.create(payment, order, actor.publicId(), key, now));
        VoidAttempt attempt = attempts.save(VoidAttempt.create(operation, 1, actor.publicId(), key, now,
                VoidAttempt.CalculationVersion.SNAPSHOT_V2));
        List<VoidAllocation> reserved = allocate(components, operation, attempt, now);
        Location location = locations.findByPublicId(order.locationId()).orElseThrow();
        audit.append(actor, "VOID_INITIATED", "PAYMENT_VOID_OPERATION", operation.publicId(),
                location.branchId(), location.id(), Map.of("orderId", order.orderId(), "attemptId", attempt.publicId(),
                        "generation", 1, "amount", amount, "currency", order.currency()));
        VoidProvider.Request request = new VoidProvider.Request(attempt.merchantRequestReference(),
                capture.merchantTransactionReference(), capture.providerTransactionNo(), capture.providerPaidAt(),
                amount.longValueExact(), now);
        return new Reservation(view(operation, attempt, reserved), true, false,
                operation.publicId(), attempt.publicId(), request);
    }

    @Transactional(propagation = Propagation.NEVER)
    public VoidView execute(Reservation reservation) {
        if (reservation.returnId() != null) return executeRefund(reservation);
        if (reservation.dispatch()) {
            if (results.claimVoid(reservation.view().orderId(), reservation.operationId(), reservation.attemptId())) {
                VoidProvider.Result result = callProvider(reservation.request());
                PaymentEvidenceWrite.record(() -> results.record(reservation.attemptId(), result));
            }
        } else if (!reservation.resume()) {
            return reservation.view();
        }
        return results.apply(reservation.view().orderId(), reservation.operationId(), reservation.attemptId());
    }

    private VoidView executeRefund(Reservation reservation) {
        UUID orderId = reservation.view().orderId();
        UUID returnId = reservation.returnId();
        UUID operationId = reservation.operationId();
        UUID attemptId = reservation.attemptId();
        if (reservation.dispatch()) {
            VoidProvider.Request request = results.claimRefund(orderId, returnId, operationId, attemptId);
            if (request != null) {
                VoidProvider.Result result = callProvider(request);
                Runnable saveEvidence = () -> results.recordRefund(orderId, returnId, operationId, attemptId, result);
                try {
                    PaymentEvidenceWrite.record(saveEvidence);
                } catch (DataIntegrityViolationException failure) {
                    if (result.providerTransactionNo() == null) throw failure;
                    // A competing payment may have bound the same provider reference after the first lookup.
                    PaymentEvidenceWrite.record(saveEvidence);
                }
            }
        }
        return results.applyRefund(orderId, returnId, operationId, attemptId);
    }

    private VoidProvider.Result callProvider(VoidProvider.Request request) {
        try {
            return provider.reverse(request);
        } catch (RuntimeException exception) {
            return new VoidProvider.Result(VoidProvider.Outcome.UNKNOWN, null, null, null, null, null);
        }
    }

    @Transactional(readOnly = true)
    public VoidView findByOrder(UUID orderId) {
        return operations.findByOrderPublicIdAndOperationKind(orderId, VOID).map(this::replay).map(Reservation::view).orElse(null);
    }

    @Transactional(readOnly = true)
    public Map<UUID, VoidView> findByOrders(Collection<UUID> orderIds) {
        if (orderIds == null || orderIds.isEmpty()) return Map.of();
        Map<UUID, VoidView> result = new LinkedHashMap<>();
        for (VoidOperation operation : operations.findByOrderPublicIdInAndOperationKind(orderIds, VOID)) {
            result.put(operation.orderPublicId(), replay(operation).view());
        }
        return Map.copyOf(result);
    }

    @Transactional
    public Reservation replay(SessionPrincipal actor, UUID orderId, String key) {
        payments.findLockedByOrderId(orderId);
        VoidOperation operation = operations.findByActorAccountPublicIdAndIdempotencyKey(actor.publicId(), key).orElse(null);
        if (operation == null) return null;
        requireVoidOrder(operation, orderId);
        return lockedReplay(operation);
    }

    @Transactional
    public Reservation retryReplay(SessionPrincipal actor, UUID orderId, String key) {
        payments.findLockedByOrderId(orderId);
        VoidAttempt attempt = attempts.findByActorAccountPublicIdAndIdempotencyKey(actor.publicId(), key).orElse(null);
        if (attempt == null) return null;
        requireVoidOrder(attempt.operation(), orderId);
        return lockedReplay(attempt.operation());
    }

    public void requireMatchingReplayOrder(SessionPrincipal actor, UUID orderId, String key, boolean retry) {
        if (attempts.countConflictingVoidKeys(actor.publicId(), key, orderId) > 0
                || (!retry && operations.countConflictingVoidKeys(actor.publicId(), key, orderId) > 0)) {
            throw conflictingVoidKey();
        }
    }

    private void requireVoidOrder(VoidOperation operation, UUID orderId) {
        if (!operation.belongsToVoidOrder(orderId)) throw conflictingVoidKey();
    }

    private BusinessConflictException conflictingVoidKey() {
        return new BusinessConflictException("IDEMPOTENCY_KEY_CONFLICT", "This idempotency key belongs to another reversal.");
    }

    @Transactional
    public Reservation retry(SessionPrincipal actor, CustomerOrder.PaymentFacts order, String key) {
        Payment payment = payments.findLockedByOrderId(order.orderId()).orElseThrow();
        requireNoReversalConflict(payment);
        VoidOperation existing = operations.findByOrderPublicIdAndOperationKind(order.orderId(), VOID)
                .orElseThrow(() -> new BusinessConflictException("VOID_NOT_FOUND", "Cancellation has no financial Void operation."));
        VoidOperation operation = operations.findLockedByPublicId(existing.publicId()).orElseThrow();
        VoidAttempt previous = attempts.findFirstByOperationOrderByGenerationDesc(operation).orElseThrow();
        if (!operation.failedRetryable()) {
            throw new BusinessConflictException("VOID_RETRY_BLOCKED", "Only a definitively failed Void may be retried; unknown outcomes require reconciliation.");
        }
        BigDecimal amount = BigDecimal.valueOf(order.totalAmount());
        var components = expectedComponents(order, previous.calculationVersion(), paidComponents);
        requireCapacity(components);
        PaymentAttempt capture = captureAttempts.findByPaymentAndStatus(payment, PaymentAttempt.Status.SUCCEEDED)
                .orElseThrow(() -> new BusinessConflictException("PAID_CAPTURE_NOT_FOUND", "Successful capture was not found."));
        validateCapture(order, capture);
        requireProviderPreconditions(capture);
        var now = clock.instant();
        operation.retry();
        VoidAttempt attempt = attempts.save(VoidAttempt.create(operation, previous.generation() + 1,
                actor.publicId(), key, now, previous.calculationVersion()));
        List<VoidAllocation> reserved = allocate(components, operation, attempt, now);
        Location location = locations.findByPublicId(order.locationId()).orElseThrow();
        audit.append(actor, "VOID_RETRY_INITIATED", "PAYMENT_VOID_OPERATION", operation.publicId(),
                location.branchId(), location.id(), Map.of("orderId", order.orderId(), "attemptId", attempt.publicId(),
                        "generation", attempt.generation(), "amount", amount));
        var request = new VoidProvider.Request(attempt.merchantRequestReference(),
                capture.merchantTransactionReference(), capture.providerTransactionNo(), capture.providerPaidAt(),
                amount.longValueExact(), now);
        return new Reservation(view(operation, attempt, reserved), true, false,
                operation.publicId(), attempt.publicId(), request);
    }

    private void requireProviderPreconditions(PaymentAttempt capture) {
        if (capture.providerTransactionNo() == null || capture.providerTransactionNo().isBlank()
                || capture.providerPaidAt() == null) {
            throw new BusinessConflictException("CAPTURE_EVIDENCE_INCOMPLETE", "Capture evidence is not sufficient for VNPAY reversal.");
        }
        provider.validatePreconditions();
    }

    public void requireMatchingRefundScope(SessionPrincipal actor, UUID orderId, UUID returnId, String key, boolean retry) {
        if (attempts.countConflictingRefundKeys(actor.publicId(), key, orderId, returnId, retry ? 1 : 0) > 0
                || (!retry && operations.countConflictingRefundKeys(actor.publicId(), key, orderId, returnId) > 0)) {
            throw conflictingVoidKey();
        }
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Reservation reserveRefund(SessionPrincipal actor, CustomerOrder.PaymentFacts order, UUID returnId,
            String key, boolean inspected, boolean retry) {
        Payment payment = payments.findLockedByOrderId(order.orderId())
                .orElseThrow(() -> new BusinessConflictException("PAID_CAPTURE_NOT_FOUND", "Paid capture was not found."));
        VoidOperation replay = refundReplay(actor, order.orderId(), returnId, key, retry);
        if (replay != null) {
            Reservation locked = lockedReplay(replay);
            return new Reservation(locked.view(), false, locked.resume(), locked.operationId(), locked.attemptId(), null, returnId);
        }
        if (!inspected) {
            throw new BusinessConflictException("RETURN_STATE_CONFLICT", "Only an inspected refund return can reserve a refund.");
        }
        requireNoReversalConflict(payment);
        VoidOperation operation = operations.findByReturnRequestPublicId(returnId)
                .map(existing -> operations.findLockedByPublicId(existing.publicId()).orElseThrow())
                .orElse(null);
        VoidAttempt previous = previousRefundAttempt(operation, key, retry);

        PaymentAttempt capture = captureAttempts.findByPaymentAndStatus(payment, PaymentAttempt.Status.SUCCEEDED)
                .orElseThrow(() -> new BusinessConflictException("PAID_CAPTURE_NOT_FOUND", "Successful capture was not found."));
        validateCapture(order, capture);
        requireProviderPreconditions(capture);
        List<RefundCaseStore.Share> shares = refundCases.approvedShares(returnId);
        BigDecimal amount = shares.stream().map(RefundCaseStore.Share::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (amount.signum() <= 0 || (previous != null && (amount.compareTo(operation.requestedAmount()) != 0
                || !matchesRefundShares(previous, shares)))) {
            throw new BusinessConflictException("REFUND_AMOUNT_MISMATCH", "The approved refund amount is missing or changed.");
        }
        BigDecimal used = allocations.usedPaymentCapacity(payment.publicId());
        requireRefundCapacity(order.orderId(), capture, shares, amount, used);
        var type = used.signum() == 0 && amount.compareTo(capture.amount()) == 0
                ? VoidProvider.ReversalType.FULL : VoidProvider.ReversalType.PARTIAL;

        var now = clock.instant();
        if (operation == null) {
            operation = operations.save(VoidOperation.createRefund(payment, order, actor.publicId(), key, now, returnId, amount));
        } else {
            operation.retry();
        }
        int generation = previous == null ? 1 : previous.generation() + 1;
        VoidAttempt attempt = attempts.save(VoidAttempt.create(operation, generation, actor.publicId(), key, now,
                VoidAttempt.CalculationVersion.SNAPSHOT_V2, type));
        List<VoidAllocation> reserved = new ArrayList<>(shares.size());
        for (RefundCaseStore.Share share : shares) {
            reserved.add(allocations.save(VoidAllocation.create(operation, attempt, share.key(), share.amount(),
                    share.quantity(), now)));
        }
        Location location = locations.findByPublicId(order.locationId()).orElseThrow();
        audit.append(actor, retry ? "REFUND_RETRY_INITIATED" : "REFUND_INITIATED", "PAYMENT_VOID_OPERATION",
                operation.publicId(), location.branchId(), location.id(), Map.of("orderId", order.orderId(),
                        "returnId", returnId, "attemptId", attempt.publicId(), "generation", generation,
                        "amount", amount, "transactionType", type.vnpCode()));
        return new Reservation(view(operation, attempt, reserved), true, false, operation.publicId(), attempt.publicId(), null, returnId);
    }

    private VoidOperation refundReplay(SessionPrincipal actor, UUID orderId, UUID returnId, String key, boolean retry) {
        VoidAttempt attempt = attempts.findByActorAccountPublicIdAndIdempotencyKey(actor.publicId(), key).orElse(null);
        if (attempt != null) {
            if (retry != (attempt.generation() > 1)) throw conflictingVoidKey();
            requireRefundScope(attempt.operation(), orderId, returnId);
        }
        if (retry) return attempt == null ? null : attempt.operation();
        VoidOperation existing = operations.findByActorAccountPublicIdAndIdempotencyKey(actor.publicId(), key).orElse(null);
        if (existing != null) requireRefundScope(existing, orderId, returnId);
        return existing;
    }

    private void requireRefundScope(VoidOperation operation, UUID orderId, UUID returnId) {
        if (operation.kind() != REFUND || !operation.orderPublicId().equals(orderId)
                || !returnId.equals(operation.returnRequestPublicId())) {
            throw conflictingVoidKey();
        }
    }

    private VoidAttempt previousRefundAttempt(VoidOperation operation, String key, boolean retry) {
        if (!retry) {
            if (operation != null) throw new BusinessConflictException("REFUND_ALREADY_INITIATED", "A refund already exists for this return.");
            return null;
        }
        if (operation == null || !operation.failedRetryable()) {
            throw new BusinessConflictException("REFUND_RETRY_BLOCKED", "Only a definitively failed refund may be retried.");
        }
        VoidAttempt latest = attempts.findFirstByOperationOrderByGenerationDesc(operation).orElseThrow();
        VoidAttempt previous = attempts.findLockedByPublicId(latest.publicId()).orElseThrow();
        if (!previous.failedDefinitively()) {
            throw new BusinessConflictException("REFUND_RETRY_BLOCKED", "The latest refund attempt requires reconciliation.");
        }
        if (attempts.existsByOperationAndIdempotencyKey(operation, key)) throw conflictingVoidKey();
        return previous;
    }

    private void requireNoReversalConflict(Payment payment) {
        if (payments.countOpenReversalConflicts(payment.publicId()) > 0) {
            throw new BusinessConflictException("REVERSAL_RECONCILIATION_REQUIRED", "This payment has conflicting reversal evidence.");
        }
    }

    private boolean matchesRefundShares(VoidAttempt previous, List<RefundCaseStore.Share> shares) {
        return RefundCaseStore.matches(shares, allocations.findLockedByAttempt(previous));
    }

    private void requireRefundCapacity(UUID orderId, PaymentAttempt capture, List<RefundCaseStore.Share> shares,
            BigDecimal amount, BigDecimal used) {
        var components = new LinkedHashMap<PaidComponentKey, BigDecimal>();
        paidComponents.read(orderId).forEach(component -> components.put(component.key(), component.amount()));
        if (used.signum() < 0 || used.add(amount).compareTo(capture.amount()) > 0
                || shares.stream().anyMatch(share -> exceedsComponentCapacity(components, share))) {
            throw new BusinessConflictException("REFUND_CAPACITY_EXCEEDED", "The refund exceeds the remaining captured amount.");
        }
    }

    private boolean exceedsComponentCapacity(Map<PaidComponentKey, BigDecimal> components, RefundCaseStore.Share share) {
        BigDecimal used = allocations.usedCapacity(share.key().type().name(), share.key().publicId());
        return used.signum() < 0
                || used.add(share.amount()).compareTo(components.getOrDefault(share.key(), BigDecimal.ZERO)) > 0;
    }

    private Reservation replay(VoidOperation operation) {
        VoidAttempt attempt = attempts.findFirstByOperationOrderByGenerationDesc(operation).orElseThrow();
        return new Reservation(view(operation, attempt, allocations.findAllByAttempt(attempt)), false, false,
                operation.publicId(), attempt.publicId(), null);
    }

    private Reservation lockedReplay(VoidOperation existing) {
        VoidOperation operation = operations.findLockedByPublicId(existing.publicId()).orElseThrow();
        VoidAttempt latest = attempts.findFirstByOperationOrderByGenerationDesc(operation).orElseThrow();
        VoidAttempt attempt = attempts.findLockedByPublicId(latest.publicId()).orElseThrow();
        return new Reservation(view(operation, attempt, allocations.findLockedByAttempt(attempt)), false,
                attempt.hasPendingResult(),
                operation.publicId(), attempt.publicId(), null);
    }

    static void validateCapture(CustomerOrder.PaymentFacts order, PaymentAttempt capture) {
        BigDecimal itemTotal = order.items().stream().map(item -> BigDecimal.valueOf(item.totalAmount()))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        if (order.items().isEmpty() || itemTotal.compareTo(BigDecimal.valueOf(order.merchandiseAmount())) != 0
                || capture.amount().compareTo(BigDecimal.valueOf(order.totalAmount())) != 0
                || !capture.currency().equals(order.currency())) {
            throw new BusinessConflictException("CAPTURE_AMOUNT_MISMATCH", "Capture must cover all immutable Order components exactly.");
        }
    }

    private void requireCapacity(Map<PaidComponentKey,BigDecimal> components) {
        for (var entry:components.entrySet()) {
            BigDecimal capacity = entry.getValue();
            if (capacity.signum() <= 0 || allocations.usedCapacity(entry.getKey().type().name(), entry.getKey().publicId()).signum() != 0) {
                throw new BusinessConflictException("VOID_CAPACITY_EXCEEDED", "Captured component has no remaining reversal capacity.");
            }
        }
    }

    private List<VoidAllocation> allocate(Map<PaidComponentKey,BigDecimal> components, VoidOperation operation,
            VoidAttempt attempt, java.time.Instant now) {
        List<VoidAllocation> reserved = new ArrayList<>();
        components.forEach((item,amount)->reserved.add(allocations.save(VoidAllocation.create(operation,attempt,item,amount,now))));
        return reserved;
    }

    static Map<PaidComponentKey,BigDecimal> expectedComponents(CustomerOrder.PaymentFacts order,
            VoidAttempt.CalculationVersion version, OrderPaidComponents reader) {
        Map<PaidComponentKey,BigDecimal> result = new LinkedHashMap<>();
        if (version == VoidAttempt.CalculationVersion.SNAPSHOT_V2) {
            reader.read(order.orderId()).forEach(component -> result.put(component.key(), component.amount()));
        } else {
            legacyComponentAmounts(order).forEach((id, amount) -> result.put(new PaidComponentKey(PaidComponentType.ORDER_ITEM, id), amount));
        }
        return result;
    }

    // Historical attempts retain the original allocation rule; never use this for new attempts.
    static Map<UUID,BigDecimal> legacyComponentAmounts(CustomerOrder.PaymentFacts order){
        List<CustomerOrder.ItemFacts> items=order.items().stream().sorted(Comparator.comparing(line->line.orderItemId().toString())).toList();
        long gross=items.stream().mapToLong(CustomerOrder.ItemFacts::totalAmount).sum()+order.shippingFeeAmount();
        long target=order.totalAmount(),used=0;record Part(UUID id,long floor,BigDecimal remainder){}var parts=new ArrayList<Part>();
        for(int i=0;i<items.size();i++){var item=items.get(i);long base=item.totalAmount()+(i==0?order.shippingFeeAmount():0);BigDecimal exact=BigDecimal.valueOf(target).multiply(BigDecimal.valueOf(base)).divide(BigDecimal.valueOf(gross),12,RoundingMode.DOWN);long floor=exact.setScale(0,RoundingMode.DOWN).longValueExact();used+=floor;parts.add(new Part(item.orderItemId(),floor,exact.subtract(BigDecimal.valueOf(floor))));}
        var ranked=parts.stream().sorted(Comparator.comparing(Part::remainder).reversed().thenComparing(p->p.id().toString())).toList();Map<UUID,Long> extra=new java.util.HashMap<>();for(long i=0;i<target-used;i++)extra.merge(ranked.get((int)i).id(),1L,Long::sum);
        Map<UUID,BigDecimal> result=new LinkedHashMap<>();parts.forEach(p->result.put(p.id(),BigDecimal.valueOf(p.floor()+extra.getOrDefault(p.id(),0L))));return result;
    }

    static VoidView view(VoidOperation operation, VoidAttempt attempt, List<VoidAllocation> allocations) {
        return new VoidView(operation.publicId(), operation.orderPublicId(), operation.status(),
                operation.requestedAmount(), operation.currency(), attempt.publicId(), attempt.generation(),
                attempt.status(), allocations.stream().map(VoidAllocation::status).distinct().toList(),
                operation.createdAt(), operation.resolvedAt());
    }

    public record Reservation(VoidView view, boolean dispatch, boolean resume, UUID operationId, UUID attemptId,
            VoidProvider.Request request, UUID returnId) {
        public Reservation(VoidView view, boolean dispatch, boolean resume, UUID operationId, UUID attemptId,
                VoidProvider.Request request) {
            this(view, dispatch, resume, operationId, attemptId, request, null);
        }
    }
    public record VoidView(UUID id, UUID orderId, String status, BigDecimal amount, String currency,
            UUID attemptId, int generation, String attemptStatus, List<String> allocationStatuses,
            java.time.Instant createdAt, java.time.Instant resolvedAt) { }
}
