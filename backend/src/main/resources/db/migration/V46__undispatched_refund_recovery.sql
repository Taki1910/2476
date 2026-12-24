ALTER TABLE payment_void_attempt ADD dispatch_protocol BIT NOT NULL
    CONSTRAINT DF_void_attempt_dispatch_protocol DEFAULT 0;

ALTER TABLE payment_refund_reconciliation_command ADD resolution_source VARCHAR(20) NOT NULL
    CONSTRAINT DF_refund_resolution_source DEFAULT 'PROVIDER_EVIDENCE';
ALTER TABLE payment_refund_reconciliation_command ALTER COLUMN settlement_reference NVARCHAR(128) NULL;
ALTER TABLE payment_refund_reconciliation_command ALTER COLUMN merchant_code VARCHAR(32) NULL;
ALTER TABLE payment_refund_reconciliation_command ALTER COLUMN capture_reference VARCHAR(64) NULL;
ALTER TABLE payment_refund_reconciliation_command ALTER COLUMN evidence_hash VARCHAR(64) NULL;
GO

ALTER TABLE payment_refund_reconciliation_command ADD CONSTRAINT CK_refund_resolution_source CHECK (
    (resolution_source = 'PROVIDER_EVIDENCE' AND settlement_reference IS NOT NULL AND merchant_code IS NOT NULL
        AND capture_reference IS NOT NULL AND evidence_hash IS NOT NULL)
    OR (resolution_source = 'NOT_DISPATCHED' AND resolution_outcome = 'DEFINITIVE_FAILED'
        AND settlement_reference IS NULL AND merchant_code IS NULL AND capture_reference IS NULL AND evidence_hash IS NULL)
);
