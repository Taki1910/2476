ALTER TABLE payment_void_attempt ADD provider_outcome VARCHAR(24) NULL;

GO

ALTER TABLE payment_void_attempt ADD CONSTRAINT CK_payment_void_attempt_provider_outcome
    CHECK (provider_outcome IN ('SUCCEEDED', 'DEFINITIVE_FAILED', 'UNKNOWN', 'REVIEW_REQUIRED'));
