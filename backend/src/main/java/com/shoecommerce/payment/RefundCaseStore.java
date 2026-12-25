package com.shoecommerce.payment;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import com.shoecommerce.order.OrderPaidComponents.PaidComponentKey;
import com.shoecommerce.order.OrderPaidComponents.PaidComponentType;

@Repository
class RefundCaseStore {
    private final JdbcTemplate jdbc;

    RefundCaseStore(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    String lock(UUID orderId, UUID fulfillmentId, UUID returnId) {
        return jdbc.query("""
                SELECT r.status FROM fulfillment_return_request r WITH (UPDLOCK, ROWLOCK)
                JOIN commerce_order o ON o.id = r.order_id
                JOIN pickup_fulfillment f ON f.id = r.fulfillment_id
                WHERE o.public_id = ? AND f.public_id = ? AND r.public_id = ?
                    AND r.location_id = f.location_id AND r.kind = 'REFUND_RETURN'
                """, (row, index) -> row.getString(1), orderId, fulfillmentId, returnId).stream().findFirst().orElse(null);
    }

    List<Share> approvedShares(UUID returnId) {
        return jdbc.query("""
                SELECT i.order_item_public_id, i.approved_refund_quantity, i.approved_refund_amount
                FROM fulfillment_return_item i JOIN fulfillment_return_request r ON r.id = i.return_request_id
                WHERE r.public_id = ? AND i.approved_refund_amount > 0
                ORDER BY i.order_item_public_id
                """, (rs, row) -> new Share(new PaidComponentKey(PaidComponentType.ORDER_ITEM,
                        rs.getObject(1, UUID.class)), rs.getLong(2), rs.getBigDecimal(3)), returnId);
    }

    void complete(UUID returnId, UUID actorId, Instant at) {
        int updated = jdbc.update("""
                UPDATE fulfillment_return_request SET status = 'CLOSED', closure_reason = 'REFUND_COMPLETED',
                    closed_by = ?, closed_at = ?, entity_version = entity_version + 1
                WHERE public_id = ? AND kind = 'REFUND_RETURN' AND status = 'INSPECTED'
                """, actorId, LocalDateTime.ofInstant(at, ZoneOffset.UTC), returnId);
        if (updated != 1) throw new IllegalStateException("Refund return is not ready to close");
    }

    void recordConflict(UUID paymentId, UUID attemptId, VoidProvider.Result result, Instant now) {
        jdbc.update("""
                INSERT INTO payment_refund_evidence_conflict
                    (payment_id, void_attempt_public_id, evidence_hash, verified_outcome, provider_transaction_no, observed_at)
                SELECT p.id, ?, ?, ?, ?, ? FROM payment p WHERE p.public_id = ?
                    AND NOT EXISTS (SELECT 1 FROM payment_refund_evidence_conflict f
                        WHERE f.payment_id = p.id AND f.evidence_hash = ?)
                """, attemptId, result.evidenceHash(), result.outcome().name(), result.providerTransactionNo(),
                LocalDateTime.ofInstant(now, ZoneOffset.UTC), paymentId, result.evidenceHash());
    }

    KnownReversal matchReversal(UUID paymentId, VnPayDetachedRefundVerifier.Evidence evidence) {
        if (evidence.result().providerTransactionNo() == null) return null;
        var matches = jdbc.query("""
                SELECT a.public_id,
                    CASE latest.delta_sign WHEN 1 THEN 'SUCCEEDED' WHEN -1 THEN 'DEFINITIVE_FAILED' ELSE a.status END,
                    CASE WHEN latest.delta_sign = 1 THEN latest.settlement_reference ELSE a.provider_transaction_no END
                FROM payment p JOIN payment_void_operation o ON o.payment_id = p.id
                JOIN payment_void_attempt a ON a.void_operation_id = o.id
                OUTER APPLY (SELECT TOP (1) c.delta_sign, c.settlement_reference
                    FROM payment_reversal_settlement_correction c JOIN payment_reversal_conflict_resolution r ON r.id = c.resolution_id
                    WHERE c.void_attempt_id = a.id AND r.payment_id = p.id ORDER BY c.id DESC) latest
                WHERE p.public_id = ? AND a.transaction_type = ? AND a.amount = ?
                    AND ((o.operation_kind = 'REFUND' AND a.dispatch_claimed_at IS NOT NULL
                          AND a.dispatch_merchant_code COLLATE Latin1_General_100_BIN2 = ?)
                        OR (o.operation_kind = 'VOID' AND a.provider_transaction_no = ?))
                    AND (a.provider_transaction_no = ? OR EXISTS (SELECT 1 FROM payment_reversal_outbound_evidence v
                        WHERE v.void_attempt_id = a.id AND v.provider_transaction_no = ?)
                        OR EXISTS (SELECT 1 FROM payment_reversal_settlement_correction c
                        JOIN payment_reversal_conflict_resolution r ON r.id = c.resolution_id
                        WHERE c.void_attempt_id = a.id AND r.payment_id = p.id AND c.delta_sign = 1 AND c.settlement_reference = ?))
                """, (row, index) -> new KnownReversal(row.getObject(1, UUID.class), row.getString(2), row.getString(3)),
                paymentId, evidence.transactionType(), evidence.amount(), evidence.merchantCode(), evidence.result().providerTransactionNo(),
                evidence.result().providerTransactionNo(), evidence.result().providerTransactionNo(), evidence.result().providerTransactionNo());
        return matches.size() == 1 ? matches.getFirst() : null;
    }

    DetachedRefundEvidenceService.Disposition findVerifiedEvidence(UUID paymentId, String hash) {
        return jdbc.query("""
                SELECT v.disposition FROM payment_verified_refund_evidence v JOIN payment p ON p.id = v.payment_id
                WHERE p.public_id = ? AND v.evidence_hash = ?
                """, (row, index) -> DetachedRefundEvidenceService.Disposition.valueOf(row.getString(1)),
                paymentId, hash).stream().findFirst().orElse(null);
    }

    void recordVerifiedEvidence(UUID paymentId, UUID attemptId, UUID actorId, VnPayDetachedRefundVerifier.Evidence evidence,
            DetachedRefundEvidenceService.Disposition disposition, Instant now) {
        var result = evidence.result();
        int written = jdbc.update("""
                INSERT INTO payment_verified_refund_evidence(payment_id, void_attempt_public_id, actor_account_public_id,
                    evidence_hash, merchant_code, capture_reference, transaction_type, amount, provider_response_id,
                    provider_transaction_no, verified_outcome, observed_at, disposition)
                SELECT id, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ? FROM payment WHERE public_id = ?
                """, attemptId, actorId, result.evidenceHash(), evidence.merchantCode(), evidence.captureReference(),
                evidence.transactionType(), evidence.amount(), result.responseId(), result.providerTransactionNo(),
                result.outcome().name(), LocalDateTime.ofInstant(now, ZoneOffset.UTC), disposition.name(), paymentId);
        if (written != 1) throw new IllegalStateException("Verified evidence payment is missing.");
    }

    record KnownReversal(UUID attemptId, String effectiveStatus, String effectiveTransactionNo) {
        boolean agreesWith(VoidProvider.Result result) {
            return effectiveStatus.equals(result.outcome().name())
                    && (result.outcome() != VoidProvider.Outcome.SUCCEEDED
                        || result.providerTransactionNo().equals(effectiveTransactionNo));
        }
    }

    Decision findDecision(UUID actorId, String key) {
        return jdbc.query("""
                SELECT void_attempt_public_id, request_fingerprint, resolution_outcome, settlement_reference, resolved_at, resolution_source
                FROM payment_refund_reconciliation_command WHERE actor_account_public_id = ? AND idempotency_key = ?
                """, RefundCaseStore::readDecision, actorId, key)
                .stream().findFirst().orElse(null);
    }

    Decision latestDecision(UUID attemptId) {
        return jdbc.query("""
                SELECT TOP (1) void_attempt_public_id, request_fingerprint, resolution_outcome, settlement_reference, resolved_at, resolution_source
                FROM payment_refund_reconciliation_command WHERE void_attempt_public_id = ? ORDER BY id DESC
                """, RefundCaseStore::readDecision, attemptId)
                .stream().findFirst().orElse(null);
    }

    private static Decision readDecision(ResultSet row, int index) throws SQLException {
        return new Decision(row.getObject(1, UUID.class), row.getString(2),
                RefundReconciliationService.Outcome.valueOf(row.getString(3)), row.getString(4),
                row.getObject(5, LocalDateTime.class).toInstant(ZoneOffset.UTC),
                RefundReconciliationService.Source.valueOf(row.getString(6)));
    }

    void recordDecision(UUID actorId, UUID attemptId, String key, String fingerprint,
            RefundReconciliationService.Evidence evidence, Instant now) {
        var at = LocalDateTime.ofInstant(now, ZoneOffset.UTC);
        jdbc.update("""
                INSERT INTO payment_refund_reconciliation_command(public_id, void_attempt_public_id,
                    actor_account_public_id, idempotency_key, request_fingerprint, resolution_outcome,
                    settlement_reference, merchant_code, capture_reference, request_reference, transaction_type, amount,
                    evidence_hash, created_at, resolved_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, UUID.randomUUID(), attemptId, actorId, key, fingerprint, evidence.outcome().name(),
                evidence.settlementReference(), evidence.merchantCode(), evidence.captureReference(), evidence.merchantRequestReference(),
                evidence.reversalType().vnpCode(), evidence.amountVnd(), evidence.evidenceHash(), at, at);
    }

    void recordUndispatchedDecision(UUID actorId, VoidAttempt attempt, String key, String fingerprint, Instant now) {
        var at = LocalDateTime.ofInstant(now, ZoneOffset.UTC);
        jdbc.update("""
                INSERT INTO payment_refund_reconciliation_command(public_id, void_attempt_public_id,
                    actor_account_public_id, idempotency_key, request_fingerprint, resolution_outcome, resolution_source,
                    request_reference, transaction_type, amount, created_at, resolved_at)
                VALUES (?, ?, ?, ?, ?, 'DEFINITIVE_FAILED', 'NOT_DISPATCHED', ?, ?, ?, ?, ?)
                """, UUID.randomUUID(), attempt.publicId(), actorId, key, fingerprint, attempt.merchantRequestReference(),
                attempt.reversalType().vnpCode(), attempt.amount(), at, at);
    }

    record Decision(UUID attemptId, String fingerprint, RefundReconciliationService.Outcome outcome,
            String settlementReference, Instant resolvedAt, RefundReconciliationService.Source source) {
        RefundReconciliationService.Resolution resolution() {
            return new RefundReconciliationService.Resolution(attemptId, outcome, resolvedAt, source);
        }
    }

    record Share(PaidComponentKey key, long quantity, BigDecimal amount) {
        boolean matches(VoidAllocation allocation) {
            return key.equals(allocation.componentKey()) && Long.valueOf(quantity).equals(allocation.quantity())
                    && amount.compareTo(allocation.amount()) == 0;
        }
    }

    static boolean matches(List<Share> shares, List<VoidAllocation> allocations) {
        return shares.size() == allocations.size()
                && shares.stream().allMatch(share -> allocations.stream().anyMatch(share::matches));
    }
}
