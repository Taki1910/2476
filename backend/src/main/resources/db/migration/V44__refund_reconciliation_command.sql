CREATE TABLE payment_refund_reconciliation_command (
    id BIGINT IDENTITY(1,1) NOT NULL CONSTRAINT PK_refund_reconciliation_command PRIMARY KEY,
    public_id UNIQUEIDENTIFIER NOT NULL CONSTRAINT UQ_refund_reconciliation_command_public_id UNIQUE,
    void_attempt_public_id UNIQUEIDENTIFIER NOT NULL REFERENCES payment_void_attempt(public_id),
    actor_account_public_id UNIQUEIDENTIFIER NOT NULL REFERENCES iam_user_account(public_id),
    idempotency_key NVARCHAR(128) COLLATE Latin1_General_100_BIN2 NOT NULL,
    request_fingerprint VARCHAR(64) NOT NULL CONSTRAINT CK_refund_reconciliation_fingerprint CHECK (LEN(request_fingerprint) = 64),
    resolution_outcome VARCHAR(24) NOT NULL CONSTRAINT CK_refund_reconciliation_outcome
        CHECK (resolution_outcome IN ('SUCCEEDED', 'DEFINITIVE_FAILED')),
    settlement_reference NVARCHAR(128) NOT NULL,
    merchant_code VARCHAR(32) NOT NULL,
    capture_reference VARCHAR(64) NOT NULL,
    request_reference VARCHAR(32) NOT NULL,
    transaction_type VARCHAR(2) NOT NULL CONSTRAINT CK_refund_reconciliation_type CHECK (transaction_type IN ('02', '03')),
    amount DECIMAL(19,0) NOT NULL CONSTRAINT CK_refund_reconciliation_amount CHECK (amount > 0),
    evidence_hash VARCHAR(64) NOT NULL CONSTRAINT CK_refund_reconciliation_evidence_hash CHECK (LEN(evidence_hash) = 64),
    created_at DATETIME2(6) NOT NULL,
    resolved_at DATETIME2(6) NOT NULL,
    CONSTRAINT UQ_refund_reconciliation_actor_key UNIQUE (actor_account_public_id, idempotency_key)
);

CREATE INDEX IX_refund_reconciliation_attempt ON payment_refund_reconciliation_command(void_attempt_public_id, id DESC);
