package com.shoecommerce.payment;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import com.shoecommerce.order.CustomerOrder;

import jakarta.persistence.*;

@Entity
@Table(name = "payment_void_operation", uniqueConstraints = {
        @UniqueConstraint(name = "UQ_payment_void_operation_actor_key", columnNames = {"actor_account_public_id", "idempotency_key"})
})
public class VoidOperation {
    enum Status { PROCESSING, SUCCEEDED, FAILED_RETRYABLE, UNKNOWN, REVIEW_REQUIRED }
    public enum Kind { VOID, REFUND }

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(name = "public_id", nullable = false, unique = true) private UUID publicId;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "payment_id", nullable = false) private Payment payment;
    @Column(name = "order_public_id", nullable = false) private UUID orderPublicId;
    @Enumerated(EnumType.STRING) @Column(name = "operation_kind", nullable = false, length = 16) private Kind operationKind;
    @Column(name = "return_request_public_id") private UUID returnRequestPublicId;
    @Column(name = "actor_account_public_id", nullable = false) private UUID actorAccountPublicId;
    @Column(name = "idempotency_key", nullable = false, length = 128) private String idempotencyKey;
    @Column(name = "requested_amount", nullable = false, precision = 19, scale = 0) private BigDecimal requestedAmount;
    @Column(nullable = false, length = 3) private String currency;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 24) private Status status;
    @Version @Column(name = "entity_version", nullable = false) private long version;
    @Column(name = "created_at", nullable = false) private Instant createdAt;
    @Column(name = "resolved_at") private Instant resolvedAt;

    protected VoidOperation() { }

    static VoidOperation create(Payment payment, CustomerOrder.PaymentFacts order, UUID actorId,
            String key, Instant now) {
        if (order == null) throw new IllegalArgumentException("Void order is missing");
        return create(payment, order, actorId, key, now, Kind.VOID, null, BigDecimal.valueOf(order.totalAmount()));
    }

    static VoidOperation createRefund(Payment payment, CustomerOrder.PaymentFacts order, UUID actorId,
            String key, Instant now, UUID returnId, BigDecimal amount) {
        if (returnId == null) throw new IllegalArgumentException("Refund return is missing");
        return create(payment, order, actorId, key, now, Kind.REFUND, returnId, amount);
    }

    private static VoidOperation create(Payment payment, CustomerOrder.PaymentFacts order, UUID actorId,
            String key, Instant now, Kind kind, UUID returnId, BigDecimal amount) {
        if (payment == null || order == null || actorId == null || key == null || key.isBlank()
                || amount == null || amount.signum() <= 0 || amount.compareTo(BigDecimal.valueOf(order.totalAmount())) > 0
                || !"VND".equals(order.currency())) {
            throw new IllegalArgumentException("Reversal operation is invalid");
        }
        VoidOperation operation = new VoidOperation();
        operation.publicId = UUID.randomUUID();
        operation.payment = payment;
        operation.orderPublicId = order.orderId();
        operation.operationKind = kind;
        operation.returnRequestPublicId = returnId;
        operation.actorAccountPublicId = actorId;
        operation.idempotencyKey = key;
        operation.requestedAmount = amount;
        operation.currency = order.currency();
        operation.status = Status.PROCESSING;
        operation.createdAt = now;
        return operation;
    }

    void retry() {
        if (status != Status.FAILED_RETRYABLE) throw new IllegalStateException("Void operation is not retryable");
        status = Status.PROCESSING;
        resolvedAt = null;
    }
    void succeed(Instant now) { requireProcessing(); status = Status.SUCCEEDED; resolvedAt = now; }
    void fail(Instant now) { requireProcessing(); status = Status.FAILED_RETRYABLE; resolvedAt = now; }
    void unknown(Instant now) { requireProcessing(); status = Status.UNKNOWN; resolvedAt = now; }
    void requireReview(Instant now) { requireProcessing(); status = Status.REVIEW_REQUIRED; resolvedAt = now; }
    void reconcile(boolean succeeded, Instant now) {
        if (status != Status.PROCESSING && status != Status.UNKNOWN && status != Status.REVIEW_REQUIRED) {
            throw new IllegalStateException("Reversal operation is not reconcilable");
        }
        status = succeeded ? Status.SUCCEEDED : Status.FAILED_RETRYABLE;
        resolvedAt = now;
    }

    void resolveConflict(boolean succeeded, Instant now) {
        if (status == Status.SUCCEEDED && !succeeded) {
            throw new IllegalStateException("A settled reversal cannot be reopened");
        }
        Status resolved = succeeded ? Status.SUCCEEDED : Status.FAILED_RETRYABLE;
        if (status == resolved) return;
        status = resolved;
        resolvedAt = now;
    }
    private void requireProcessing() { if (status != Status.PROCESSING) throw new IllegalStateException("Void operation is not processing"); }

    boolean matches(UUID actorId, String key, UUID orderId) { return actorAccountPublicId.equals(actorId) && idempotencyKey.equals(key) && orderPublicId.equals(orderId); }
    boolean processing() { return status == Status.PROCESSING; }
    boolean failedRetryable() { return status == Status.FAILED_RETRYABLE; }
    UUID publicId() { return publicId; }
    UUID orderPublicId() { return orderPublicId; }
    Kind kind() { return operationKind; }
    UUID returnRequestPublicId() { return returnRequestPublicId; }
    boolean belongsToVoidOrder(UUID orderId) { return operationKind == Kind.VOID && orderPublicId.equals(orderId); }
    UUID actorAccountPublicId() { return actorAccountPublicId; }
    String idempotencyKey() { return idempotencyKey; }
    Payment payment() { return payment; }
    BigDecimal requestedAmount() { return requestedAmount; }
    String currency() { return currency; }
    String status() { return status.name(); }
    Instant createdAt() { return createdAt; }
    Instant resolvedAt() { return resolvedAt; }
}
