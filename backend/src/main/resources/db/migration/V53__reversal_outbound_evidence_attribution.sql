CREATE TABLE payment_reversal_outbound_evidence (
    void_attempt_id BIGINT NOT NULL REFERENCES payment_void_attempt(id),
    evidence_hash VARCHAR(64) NOT NULL CONSTRAINT CK_reversal_outbound_hash CHECK (LEN(evidence_hash) = 64),
    verified_outcome VARCHAR(24) NOT NULL,
    provider_transaction_no VARCHAR(32) NULL,
    recorded_at DATETIME2(6) NOT NULL,
    CONSTRAINT PK_reversal_outbound_evidence PRIMARY KEY (void_attempt_id, evidence_hash),
    CONSTRAINT CK_reversal_outbound_outcome CHECK (
        verified_outcome = 'DEFINITIVE_FAILED' OR (verified_outcome = 'SUCCEEDED' AND provider_transaction_no IS NOT NULL))
);

CREATE INDEX IX_reversal_outbound_number ON payment_reversal_outbound_evidence(provider_transaction_no, void_attempt_id)
    WHERE provider_transaction_no IS NOT NULL;
