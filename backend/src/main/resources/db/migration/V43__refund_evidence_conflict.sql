CREATE TABLE payment_refund_evidence_conflict (
    id BIGINT IDENTITY(1,1) NOT NULL CONSTRAINT PK_payment_refund_evidence_conflict PRIMARY KEY,
    payment_id BIGINT NOT NULL REFERENCES payment(id),
    void_attempt_public_id UNIQUEIDENTIFIER NULL REFERENCES payment_void_attempt(public_id),
    evidence_hash VARCHAR(64) NOT NULL CONSTRAINT CK_payment_refund_conflict_hash CHECK (LEN(evidence_hash) = 64),
    verified_outcome VARCHAR(24) NOT NULL CONSTRAINT CK_payment_refund_conflict_outcome
        CHECK (verified_outcome IN ('SUCCEEDED', 'DEFINITIVE_FAILED')),
    provider_transaction_no VARCHAR(32) NULL,
    observed_at DATETIME2(6) NOT NULL,
    resolved_at DATETIME2(6) NULL,
    resolved_by UNIQUEIDENTIFIER NULL REFERENCES iam_user_account(public_id),
    CONSTRAINT UQ_payment_refund_conflict_evidence UNIQUE (payment_id, evidence_hash),
    CONSTRAINT CK_payment_refund_conflict_resolution CHECK (
        (resolved_at IS NULL AND resolved_by IS NULL) OR (resolved_at IS NOT NULL AND resolved_by IS NOT NULL)
    )
);

CREATE INDEX IX_payment_refund_conflict_open ON payment_refund_evidence_conflict(payment_id)
    WHERE resolved_at IS NULL;
