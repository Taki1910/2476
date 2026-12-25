CREATE TABLE payment_reversal_conflict_decision (
    resolution_id BIGINT NOT NULL REFERENCES payment_reversal_conflict_resolution(id),
    void_attempt_id BIGINT NOT NULL REFERENCES payment_void_attempt(id),
    outcome VARCHAR(24) NOT NULL,
    source VARCHAR(24) NOT NULL,
    evidence_hash VARCHAR(64) NULL,
    provider_transaction_no VARCHAR(32) NULL,
    CONSTRAINT PK_reversal_conflict_decision PRIMARY KEY (resolution_id, void_attempt_id),
    CONSTRAINT CK_reversal_conflict_decision_source CHECK (
        (source = 'NOT_DISPATCHED' AND outcome = 'DEFINITIVE_FAILED' AND evidence_hash IS NULL AND provider_transaction_no IS NULL)
        OR (source = 'VERIFIED_PROVIDER' AND evidence_hash IS NOT NULL AND LEN(evidence_hash) = 64
           AND (outcome = 'DEFINITIVE_FAILED' OR (outcome = 'SUCCEEDED' AND provider_transaction_no IS NOT NULL)))
    )
);

CREATE TABLE payment_reversal_settlement_identity (
    provider_transaction_no VARCHAR(32) NOT NULL CONSTRAINT PK_reversal_settlement_identity PRIMARY KEY,
    void_attempt_public_id UNIQUEIDENTIFIER NOT NULL REFERENCES payment_void_attempt(public_id)
);
