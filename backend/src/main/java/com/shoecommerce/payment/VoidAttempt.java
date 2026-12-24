package com.shoecommerce.payment;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.*;

@Entity
@Table(name = "payment_void_attempt", uniqueConstraints = {
        @UniqueConstraint(name = "UQ_payment_void_attempt_generation", columnNames = {"void_operation_id", "generation"}),
        @UniqueConstraint(name = "UQ_payment_void_attempt_key", columnNames = {"void_operation_id", "idempotency_key"}),
        @UniqueConstraint(name = "UQ_payment_void_attempt_actor_key", columnNames = {"actor_account_public_id", "idempotency_key"})
})
public class VoidAttempt {
    enum Status { CREATED, SUCCEEDED, DEFINITIVE_FAILED, UNKNOWN, REVIEW_REQUIRED }
    enum CalculationVersion { LEGACY_V1, SNAPSHOT_V2 }

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(name = "public_id", nullable = false, unique = true) private UUID publicId;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "void_operation_id", nullable = false) private VoidOperation operation;
    @Column(nullable = false) private int generation;
    @Column(name = "actor_account_public_id", nullable = false) private UUID actorAccountPublicId;
    @Column(name = "idempotency_key", nullable = false, length = 128) private String idempotencyKey;
    @Column(name = "merchant_request_reference", nullable = false, unique = true, length = 32) private String merchantRequestReference;
    @Column(nullable = false, precision = 19, scale = 0) private BigDecimal amount;
    @Column(name = "transaction_type", nullable = false, length = 2) private String transactionType;
    @Column(name = "dispatch_claimed_at") private Instant dispatchClaimedAt;
    @Column(name = "dispatch_merchant_code", length = 32) private String dispatchMerchantCode;
    @Column(name = "dispatch_protocol", nullable = false) private boolean dispatchProtocol;
    @Enumerated(EnumType.STRING) @Column(name = "calculation_version", nullable = false, length = 16)
    private CalculationVersion calculationVersion;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 24) private Status status;
    @Enumerated(EnumType.STRING) @Column(name = "provider_outcome", length = 24) private VoidProvider.Outcome providerOutcome;
    @Column(name = "provider_response_id", length = 32) private String providerResponseId;
    @Column(name = "provider_response_code", length = 8) private String providerResponseCode;
    @Column(name = "provider_transaction_status", length = 8) private String providerTransactionStatus;
    @Column(name = "provider_transaction_no", length = 32) private String providerTransactionNo;
    @Column(name = "provider_evidence_hash", length = 64) private String providerEvidenceHash;
    @Column(name = "created_at", nullable = false) private Instant createdAt;
    @Column(name = "resolved_at") private Instant resolvedAt;

    protected VoidAttempt() { }

    static VoidAttempt create(VoidOperation operation, int generation, UUID actorId, String key, Instant now,
            CalculationVersion calculationVersion) {
        return create(operation, generation, actorId, key, now, calculationVersion, VoidProvider.ReversalType.FULL);
    }

    static VoidAttempt create(VoidOperation operation, int generation, UUID actorId, String key, Instant now,
            CalculationVersion calculationVersion, VoidProvider.ReversalType reversalType) {
        if (operation == null || generation <= 0 || actorId == null || key == null || key.isBlank() || calculationVersion == null) {
            throw new IllegalArgumentException("Void attempt is invalid");
        }
        VoidAttempt attempt = new VoidAttempt();
        attempt.publicId = UUID.randomUUID();
        attempt.operation = operation;
        attempt.generation = generation;
        attempt.actorAccountPublicId = actorId;
        attempt.idempotencyKey = key;
        attempt.merchantRequestReference = UUID.randomUUID().toString().replace("-", "");
        attempt.amount = operation.requestedAmount();
        attempt.transactionType = reversalType.vnpCode();
        attempt.dispatchProtocol = operation.kind() == VoidOperation.Kind.REFUND;
        attempt.calculationVersion = calculationVersion;
        attempt.status = Status.CREATED;
        attempt.createdAt = now;
        return attempt;
    }

    void record(VoidProvider.Result result) {
        if (result.equals(recordedResult())) return;
        if (status != Status.CREATED || providerOutcome != null) {
            throw new IllegalStateException("Void attempt already has a provider outcome");
        }
        providerOutcome = result.outcome();
        providerResponseId = result.responseId();
        providerResponseCode = result.responseCode();
        providerTransactionStatus = result.transactionStatus();
        providerTransactionNo = result.providerTransactionNo();
        providerEvidenceHash = result.evidenceHash();
    }

    VoidProvider.Result recordedResult() {
        return providerOutcome == null ? null : new VoidProvider.Result(providerOutcome, providerResponseId,
                providerResponseCode, providerTransactionStatus, providerTransactionNo, providerEvidenceHash);
    }

    boolean hasPendingResult() { return status == Status.CREATED && providerOutcome != null; }
    boolean failedDefinitively() { return status == Status.DEFINITIVE_FAILED; }
    boolean dispatchClaimed() { return dispatchClaimedAt != null; }
    boolean provablyUndispatchedRefund() {
        return dispatchProtocol && operation.kind() == VoidOperation.Kind.REFUND
                && created() && !dispatchClaimed() && dispatchMerchantCode == null && providerOutcome == null;
    }
    boolean created() { return status == Status.CREATED; }
    boolean reconcilable() { return created() || status == Status.UNKNOWN || status == Status.REVIEW_REQUIRED; }

    void reconcile(boolean succeeded, String settlementReference, Instant now) {
        if (!reconcilable() || hasPendingResult()) throw new IllegalStateException("Reversal attempt is not reconcilable");
        if (succeeded) {
            if (!dispatchClaimed() || (providerTransactionNo != null && !providerTransactionNo.equals(settlementReference))) {
                throw new IllegalStateException("Settlement reference disagrees with the reversal attempt");
            }
            providerTransactionNo = settlementReference;
        }
        status = succeeded ? Status.SUCCEEDED : Status.DEFINITIVE_FAILED;
        resolvedAt = now;
    }

    void resolveClaimedConflict(boolean succeeded, String settlementReference, Instant now) {
        if (!dispatchClaimed() || !reconcilable()) throw new IllegalStateException("Reversal is not pending provider resolution");
        if (succeeded) {
            if (providerTransactionNo != null && !providerTransactionNo.equals(settlementReference)) {
                throw new IllegalStateException("Settlement reference disagrees with the reversal attempt");
            }
            providerTransactionNo = settlementReference;
        }
        status = succeeded ? Status.SUCCEEDED : Status.DEFINITIVE_FAILED;
        resolvedAt = now;
    }

    boolean claimDispatch(Instant now) {
        if (status != Status.CREATED || dispatchClaimed() || providerOutcome != null) return false;
        dispatchClaimedAt = now;
        return true;
    }

    boolean claimRefundDispatch(String merchantCode, Instant now) {
        if (!provablyUndispatchedRefund() || !claimDispatch(now)) return false;
        dispatchMerchantCode = merchantCode;
        return true;
    }

    void cancelUndispatchedRefund(Instant now) {
        if (!provablyUndispatchedRefund()) throw new IllegalStateException("Refund may have been dispatched");
        reconcile(false, null, now);
    }

    VoidProvider.ReversalType reversalType() {
        return switch (transactionType) {
            case "02" -> VoidProvider.ReversalType.FULL;
            case "03" -> VoidProvider.ReversalType.PARTIAL;
            default -> throw new IllegalStateException("Invalid reversal transaction type");
        };
    }

    void applyRecorded(Instant now) {
        if (!hasPendingResult()) throw new IllegalStateException("Void attempt has no pending provider outcome");
        resolvedAt = now;
        status = switch (providerOutcome) {
            case SUCCEEDED -> Status.SUCCEEDED;
            case DEFINITIVE_FAILED -> Status.DEFINITIVE_FAILED;
            case UNKNOWN -> Status.UNKNOWN;
            case REVIEW_REQUIRED -> Status.REVIEW_REQUIRED;
        };
    }

    UUID publicId() { return publicId; }
    VoidOperation operation() { return operation; }
    int generation() { return generation; }
    UUID actorAccountPublicId() { return actorAccountPublicId; }
    String idempotencyKey() { return idempotencyKey; }
    String merchantRequestReference() { return merchantRequestReference; }
    String dispatchMerchantCode() { return dispatchMerchantCode; }
    String providerTransactionNo() { return providerTransactionNo; }
    BigDecimal amount() { return amount; }
    CalculationVersion calculationVersion() { return calculationVersion; }
    String status() { return status.name(); }
    Instant createdAt() { return createdAt; }
    Instant resolvedAt() { return resolvedAt; }
}
