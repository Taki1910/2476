CREATE TABLE payment_verified_refund_evidence (
    id BIGINT IDENTITY(1,1) NOT NULL CONSTRAINT PK_verified_refund_evidence PRIMARY KEY,
    payment_id BIGINT NOT NULL REFERENCES payment(id),
    void_attempt_public_id UNIQUEIDENTIFIER NULL REFERENCES payment_void_attempt(public_id),
    actor_account_public_id UNIQUEIDENTIFIER NOT NULL REFERENCES iam_user_account(public_id),
    evidence_hash VARCHAR(64) NOT NULL CONSTRAINT CK_verified_refund_evidence_hash CHECK (LEN(evidence_hash) = 64),
    merchant_code VARCHAR(32) NOT NULL,
    capture_reference VARCHAR(100) NOT NULL,
    transaction_type VARCHAR(2) NOT NULL CONSTRAINT CK_verified_refund_evidence_type CHECK (transaction_type IN ('02', '03')),
    amount DECIMAL(19,0) NOT NULL CONSTRAINT CK_verified_refund_evidence_amount CHECK (amount > 0),
    provider_response_id VARCHAR(32) NOT NULL,
    provider_transaction_no VARCHAR(32) NULL,
    verified_outcome VARCHAR(24) NOT NULL,
    observed_at DATETIME2(6) NOT NULL,
    disposition VARCHAR(24) NOT NULL,
    CONSTRAINT UQ_verified_refund_evidence_hash UNIQUE (payment_id, evidence_hash),
    CONSTRAINT CK_verified_refund_evidence_outcome CHECK (
        verified_outcome = 'DEFINITIVE_FAILED' OR (verified_outcome = 'SUCCEEDED' AND provider_transaction_no IS NOT NULL)),
    CONSTRAINT CK_verified_refund_evidence_disposition CHECK (
        disposition = 'REVIEW_REQUIRED' OR (disposition = 'MATCHED' AND void_attempt_public_id IS NOT NULL))
);
