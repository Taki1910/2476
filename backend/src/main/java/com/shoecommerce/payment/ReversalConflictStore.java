package com.shoecommerce.payment;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import com.shoecommerce.order.OrderPaidComponents.PaidComponentKey;
import com.shoecommerce.order.OrderPaidComponents.PaidComponentType;

@Repository
class ReversalConflictStore {
    private final JdbcTemplate jdbc;

    ReversalConflictStore(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    Resolution replay(UUID actor, String key) {
        return jdbc.query("""
                SELECT public_id, request_fingerprint FROM payment_reversal_conflict_resolution
                WHERE actor_account_public_id = ? AND idempotency_key = ?
                """, (row, index) -> new Resolution(row.getObject(1, UUID.class), row.getString(2)), actor, key)
                .stream().findFirst().orElse(null);
    }

    List<Proof> openConflicts(UUID paymentId) {
        return jdbc.query("""
                SELECT void_attempt_public_id, verified_outcome, provider_transaction_no, evidence_hash
                FROM payment_refund_evidence_conflict WHERE resolved_at IS NULL
                AND payment_id = (SELECT id FROM payment WHERE public_id = ?) ORDER BY id
                """, (row, index) -> new Proof(row.getObject(1, UUID.class), row.getString(2), row.getString(3), row.getString(4)), paymentId);
    }

    List<Proof> availableProof(UUID paymentId) {
        return jdbc.query("""
                WITH scoped_attempt AS (
                    SELECT a.* FROM payment_void_attempt a JOIN payment_void_operation o ON o.id = a.void_operation_id
                    JOIN payment p ON p.id = o.payment_id WHERE p.public_id = ?
                )
                SELECT a.public_id, a.provider_outcome, a.provider_transaction_no, a.provider_evidence_hash
                FROM scoped_attempt a WHERE a.dispatch_claimed_at IS NOT NULL AND a.provider_evidence_hash IS NOT NULL
                    AND a.provider_outcome IN ('SUCCEEDED', 'DEFINITIVE_FAILED')
                UNION
                SELECT a.public_id, v.verified_outcome, v.provider_transaction_no, v.evidence_hash
                FROM scoped_attempt a JOIN payment_reversal_outbound_evidence v ON v.void_attempt_id = a.id
                UNION
                SELECT v.void_attempt_public_id, v.verified_outcome, v.provider_transaction_no, v.evidence_hash
                FROM payment_verified_refund_evidence v JOIN payment p ON p.id = v.payment_id WHERE p.public_id = ?
                UNION
                SELECT f.void_attempt_public_id, f.verified_outcome, f.provider_transaction_no, f.evidence_hash
                FROM payment_refund_evidence_conflict f JOIN payment p ON p.id = f.payment_id WHERE p.public_id = ?
                ORDER BY 1, 4
                """, (row, index) -> new Proof(row.getObject(1, UUID.class), row.getString(2), row.getString(3), row.getString(4)),
                paymentId, paymentId, paymentId);
    }

    VnPayDetachedRefundVerifier.Evidence detached(UUID paymentId, String hash) {
        return jdbc.query("""
                SELECT v.merchant_code, v.capture_reference, v.transaction_type, v.amount, v.verified_outcome,
                    v.provider_response_id, v.provider_transaction_no
                FROM payment_verified_refund_evidence v JOIN payment p ON p.id = v.payment_id
                WHERE p.public_id = ? AND v.evidence_hash = ? AND v.void_attempt_public_id IS NULL
                """, (row, index) -> new VnPayDetachedRefundVerifier.Evidence(row.getString(1), row.getString(2),
                    row.getString(3), row.getBigDecimal(4).longValueExact(), new VoidProvider.Result(
                        VoidProvider.Outcome.valueOf(row.getString(5)), row.getString(6), null, null, row.getString(7), hash)),
                paymentId, hash).stream().findFirst().orElse(null);
    }

    Proof proof(UUID paymentId, UUID attemptId, String hash) {
        return jdbc.query("""
                SELECT r.verified_outcome, r.provider_transaction_no FROM payment_verified_refund_evidence r
                JOIN payment p ON p.id = r.payment_id WHERE p.public_id = ? AND r.void_attempt_public_id = ? AND r.evidence_hash = ?
                UNION
                SELECT f.verified_outcome, f.provider_transaction_no FROM payment_refund_evidence_conflict f
                JOIN payment p ON p.id = f.payment_id WHERE p.public_id = ? AND f.void_attempt_public_id = ? AND f.evidence_hash = ?
                UNION
                SELECT a.provider_outcome, a.provider_transaction_no FROM payment_void_attempt a
                JOIN payment_void_operation o ON o.id = a.void_operation_id JOIN payment p ON p.id = o.payment_id
                WHERE p.public_id = ? AND a.public_id = ? AND a.provider_evidence_hash = ? AND a.dispatch_claimed_at IS NOT NULL
                    AND a.provider_outcome IN ('SUCCEEDED', 'DEFINITIVE_FAILED')
                UNION
                SELECT v.verified_outcome, v.provider_transaction_no FROM payment_reversal_outbound_evidence v
                JOIN payment_void_attempt a ON a.id = v.void_attempt_id JOIN payment_void_operation o ON o.id = a.void_operation_id
                JOIN payment p ON p.id = o.payment_id WHERE p.public_id = ? AND a.public_id = ? AND v.evidence_hash = ?
                """, (row, index) -> new Proof(attemptId, row.getString(1), row.getString(2), hash),
                paymentId, attemptId, hash, paymentId, attemptId, hash, paymentId, attemptId, hash, paymentId, attemptId, hash)
                .stream().reduce((a, b) -> { throw new IllegalStateException("Conflicting stored provider proof"); }).orElse(null);
    }

    int corrections(UUID paymentId, UUID attemptId) {
        return jdbc.queryForObject("""
                SELECT COALESCE(SUM(CAST(c.delta_sign AS int)), 0) FROM payment_reversal_settlement_correction c
                JOIN payment_reversal_conflict_resolution r ON r.id = c.resolution_id JOIN payment p ON p.id = r.payment_id
                JOIN payment_void_attempt a ON a.id = c.void_attempt_id WHERE p.public_id = ? AND a.public_id = ?
                """, Integer.class, paymentId, attemptId);
    }

    Proof latestDecision(UUID paymentId, UUID attemptId) {
        return jdbc.query("""
                SELECT TOP (1) d.outcome, d.provider_transaction_no, d.evidence_hash FROM payment_reversal_conflict_decision d
                JOIN payment_reversal_conflict_resolution r ON r.id = d.resolution_id JOIN payment p ON p.id = r.payment_id
                JOIN payment_void_attempt a ON a.id = d.void_attempt_id
                WHERE p.public_id = ? AND a.public_id = ? ORDER BY r.id DESC
                """, (row, index) -> new Proof(attemptId, row.getString(1), row.getString(2), row.getString(3)), paymentId, attemptId)
                .stream().findFirst().orElse(null);
    }

    String correctedNumber(UUID paymentId, UUID attemptId) {
        return jdbc.query("""
                SELECT TOP (1) c.settlement_reference FROM payment_reversal_settlement_correction c
                JOIN payment_reversal_conflict_resolution r ON r.id = c.resolution_id JOIN payment p ON p.id = r.payment_id
                JOIN payment_void_attempt a ON a.id = c.void_attempt_id
                WHERE p.public_id = ? AND a.public_id = ? AND c.delta_sign = 1 ORDER BY c.id DESC
                """, (row, index) -> row.getString(1), paymentId, attemptId).stream().findFirst().orElse(null);
    }

    boolean recordedUndispatched(UUID paymentId, UUID attemptId) {
        return jdbc.queryForObject("""
                SELECT COUNT(*) FROM payment_reversal_conflict_decision d
                JOIN payment_reversal_conflict_resolution r ON r.id = d.resolution_id JOIN payment p ON p.id = r.payment_id
                JOIN payment_void_attempt a ON a.id = d.void_attempt_id
                WHERE p.public_id = ? AND a.public_id = ? AND d.source = 'NOT_DISPATCHED'
                """, Integer.class, paymentId, attemptId) > 0;
    }

    Map<PaidComponentKey, BigDecimal> consumedCapacity(UUID paymentId) {
        return jdbc.query("""
                SELECT e.component_type, COALESCE(e.component_public_id, e.shipping_order_public_id), SUM(e.amount)
                FROM payment_reversal_component_effect e JOIN payment p ON p.id = e.payment_id WHERE p.public_id = ?
                GROUP BY e.component_type, COALESCE(e.component_public_id, e.shipping_order_public_id)
                """, rows -> {
                    var amounts = new java.util.HashMap<PaidComponentKey, BigDecimal>();
                    while (rows.next()) {
                        amounts.put(new PaidComponentKey(PaidComponentType.valueOf(rows.getString(1)), rows.getObject(2, UUID.class)),
                                rows.getBigDecimal(3));
                    }
                    return amounts;
                }, paymentId);
    }

    UUID numberOwner(String number) {
        return jdbc.query("""
                SELECT void_attempt_public_id FROM payment_reversal_settlement_identity WITH (UPDLOCK, HOLDLOCK)
                WHERE provider_transaction_no = ?
                """, (row, index) -> row.getObject(1, UUID.class), number).stream().findFirst().orElse(null);
    }

    boolean numberBelongsElsewhere(String number, UUID attemptId) {
        UUID owner = numberOwner(number);
        if (owner == null) {
            owner = jdbc.query("SELECT public_id FROM payment_void_attempt WHERE provider_transaction_no = ?",
                    (row, index) -> row.getObject(1, UUID.class), number).stream().findFirst().orElse(null);
        }
        if (owner != null) return !owner.equals(attemptId);
        return jdbc.queryForObject("""
                SELECT COUNT(*) FROM payment_reversal_outbound_evidence e JOIN payment_void_attempt a ON a.id = e.void_attempt_id
                WHERE e.provider_transaction_no = ? AND a.public_id <> ? AND e.verified_outcome = 'SUCCEEDED'
                """, Integer.class, number, attemptId) > 0;
    }

    void recordOutbound(UUID attemptId, VoidProvider.Result result, Instant now) {
        jdbc.update("""
                INSERT INTO payment_reversal_outbound_evidence(void_attempt_id, evidence_hash, verified_outcome,
                    provider_transaction_no, recorded_at)
                SELECT a.id, ?, ?, ?, ? FROM payment_void_attempt a WHERE a.public_id = ? AND a.dispatch_claimed_at IS NOT NULL
                AND NOT EXISTS (SELECT 1 FROM payment_reversal_outbound_evidence e WHERE e.void_attempt_id = a.id AND e.evidence_hash = ?)
                """, result.evidenceHash(), result.outcome().name(), result.providerTransactionNo(), timestamp(now), attemptId,
                result.evidenceHash());
    }

    void bindNumber(String number, UUID attemptId) {
        UUID owner = numberOwner(number);
        if (owner == null) {
            written(jdbc.update("INSERT INTO payment_reversal_settlement_identity VALUES (?, ?)", number, attemptId));
        } else if (!owner.equals(attemptId)) {
            throw new IllegalStateException("Settlement identity is owned by another attempt");
        }
    }

    void start(UUID resolution, UUID payment, UUID actor, String key, String fingerprint, Instant now) {
        written(jdbc.update("""
                INSERT INTO payment_reversal_conflict_resolution(public_id, payment_id, actor_account_public_id,
                    idempotency_key, request_fingerprint, committed_at)
                SELECT ?, p.id, ?, ?, ?, ? FROM payment p WHERE p.public_id = ?
                """, resolution, actor, key, fingerprint, timestamp(now), payment));
    }

    void record(UUID resolution, UUID attemptId, Proof proof, int correction) {
        written(jdbc.update("""
                INSERT INTO payment_reversal_conflict_decision(resolution_id, void_attempt_id, outcome, source,
                    evidence_hash, provider_transaction_no)
                SELECT r.id, a.id, ?, ?, ?, ? FROM payment_reversal_conflict_resolution r
                JOIN payment_void_operation o ON o.payment_id = r.payment_id JOIN payment_void_attempt a ON a.void_operation_id = o.id
                WHERE r.public_id = ? AND a.public_id = ?
                """, proof.outcome(), proof.hash() == null ? "NOT_DISPATCHED" : "VERIFIED_PROVIDER", proof.hash(), proof.number(),
                resolution, attemptId));
        if (correction == 0) return;
        written(jdbc.update("""
                INSERT INTO payment_reversal_settlement_correction(public_id, resolution_id, void_attempt_id,
                    delta_sign, settlement_reference, evidence_hash)
                SELECT ?, r.id, a.id, ?, ?, ? FROM payment_reversal_conflict_resolution r
                JOIN payment_void_operation o ON o.payment_id = r.payment_id JOIN payment_void_attempt a ON a.void_operation_id = o.id
                WHERE r.public_id = ? AND a.public_id = ?
                """, UUID.randomUUID(), correction, proof.number() == null ? proof.hash() : proof.number(), proof.hash(),
                resolution, attemptId));
    }

    void close(UUID paymentId, UUID actor, Instant now, int expected) {
        if (jdbc.update("""
                UPDATE payment_refund_evidence_conflict SET resolved_at = ?, resolved_by = ?
                WHERE resolved_at IS NULL AND payment_id = (SELECT id FROM payment WHERE public_id = ?)
                """, timestamp(now), actor, paymentId) != expected) {
            throw new IllegalStateException("Payment conflict set changed while locked");
        }
    }

    private static void written(int count) {
        if (count != 1) throw new IllegalStateException("Reconciliation must write exactly one scoped record");
    }

    private static LocalDateTime timestamp(Instant instant) { return LocalDateTime.ofInstant(instant, ZoneOffset.UTC); }

    record Resolution(UUID id, String fingerprint) { }

    record Proof(UUID attemptId, String outcome, String number, String hash) {
        boolean succeeded() { return "SUCCEEDED".equals(outcome); }
        boolean agrees(Proof other) {
            return outcome.equals(other.outcome) && (!succeeded() || Objects.equals(number, other.number));
        }
    }
}
