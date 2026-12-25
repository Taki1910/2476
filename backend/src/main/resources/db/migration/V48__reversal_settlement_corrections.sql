CREATE TABLE payment_reversal_conflict_resolution (
    id BIGINT IDENTITY(1,1) NOT NULL CONSTRAINT PK_reversal_conflict_resolution PRIMARY KEY,
    public_id UNIQUEIDENTIFIER NOT NULL CONSTRAINT UQ_reversal_conflict_resolution_public UNIQUE,
    payment_id BIGINT NOT NULL REFERENCES payment(id),
    actor_account_public_id UNIQUEIDENTIFIER NOT NULL REFERENCES iam_user_account(public_id),
    idempotency_key NVARCHAR(128) COLLATE Latin1_General_100_BIN2 NOT NULL,
    request_fingerprint VARCHAR(64) NOT NULL CONSTRAINT CK_reversal_resolution_fingerprint CHECK (LEN(request_fingerprint) = 64),
    committed_at DATETIME2(6) NOT NULL,
    CONSTRAINT UQ_reversal_resolution_actor_key UNIQUE (actor_account_public_id, idempotency_key)
);

CREATE TABLE payment_reversal_settlement_correction (
    id BIGINT IDENTITY(1,1) NOT NULL CONSTRAINT PK_reversal_settlement_correction PRIMARY KEY,
    public_id UNIQUEIDENTIFIER NOT NULL CONSTRAINT UQ_reversal_settlement_correction_public UNIQUE,
    resolution_id BIGINT NOT NULL REFERENCES payment_reversal_conflict_resolution(id),
    void_attempt_id BIGINT NOT NULL REFERENCES payment_void_attempt(id),
    delta_sign SMALLINT NOT NULL CONSTRAINT CK_reversal_correction_sign CHECK (delta_sign IN (-1, 1)),
    settlement_reference NVARCHAR(128) NOT NULL,
    evidence_hash VARCHAR(64) NOT NULL CONSTRAINT CK_reversal_correction_evidence_hash CHECK (LEN(evidence_hash) = 64),
    CONSTRAINT UQ_reversal_correction_resolution_attempt UNIQUE (resolution_id, void_attempt_id)
);

CREATE INDEX IX_reversal_correction_attempt ON payment_reversal_settlement_correction(void_attempt_id, id);
GO

CREATE VIEW payment_reversal_component_effect AS
    SELECT a.public_id AS reference_id, op.payment_id, a.void_operation_id, a.void_attempt_id,
           a.component_type, a.component_public_id, a.shipping_order_public_id, a.amount,
           a.status, a.resolved_at, CAST(0 AS BIT) AS is_correction
    FROM payment_void_allocation a
    JOIN payment_void_operation op ON op.id = a.void_operation_id
    WHERE a.status IN ('ACTIVE', 'SUCCEEDED')
    UNION ALL
    SELECT c.public_id, op.payment_id, a.void_operation_id, a.void_attempt_id,
           a.component_type, a.component_public_id, a.shipping_order_public_id,
           CAST(c.delta_sign * a.amount AS DECIMAL(19,0)), 'SUCCEEDED', resolution.committed_at, CAST(1 AS BIT)
    FROM payment_reversal_settlement_correction c
    JOIN payment_reversal_conflict_resolution resolution ON resolution.id = c.resolution_id
    JOIN payment_void_attempt attempt ON attempt.id = c.void_attempt_id
    JOIN payment_void_operation op ON op.id = attempt.void_operation_id AND op.payment_id = resolution.payment_id
    JOIN payment_void_allocation a ON a.void_attempt_id = attempt.id AND a.void_operation_id = op.id
    WHERE a.status IN ('SUCCEEDED', 'RELEASED');
