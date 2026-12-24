ALTER TABLE payment_refund_evidence_conflict ADD public_id UNIQUEIDENTIFIER NOT NULL
    CONSTRAINT DF_refund_evidence_public_id DEFAULT NEWID();
GO
ALTER TABLE payment_refund_evidence_conflict ADD CONSTRAINT UQ_refund_evidence_public_id UNIQUE (public_id);
GO

CREATE VIEW report_reversal_exception AS
    SELECT CASE op.operation_kind WHEN 'REFUND' THEN 'REFUND_RECONCILIATION' ELSE 'VOID_RECONCILIATION' END AS category,
           op.public_id AS reference_id, o.id AS order_id, o.public_id AS order_public_id, o.responsible_branch_public_id,
           op.status, op.requested_amount AS amount, op.resolved_at AS occurred_at, CAST(0 AS BIT) AS wait_for_grace
    FROM payment_void_operation op JOIN commerce_order o ON o.public_id = op.order_public_id
    WHERE op.status IN ('UNKNOWN', 'REVIEW_REQUIRED')
    UNION ALL
    SELECT CASE op.operation_kind WHEN 'REFUND' THEN 'REFUND_RECONCILIATION' ELSE 'VOID_RECONCILIATION' END,
           a.public_id, o.id, o.public_id, o.responsible_branch_public_id, a.status, a.amount, a.resolved_at, CAST(0 AS BIT)
    FROM payment_void_allocation a
    JOIN payment_void_operation op ON op.id = a.void_operation_id
    JOIN commerce_order o ON o.public_id = op.order_public_id
    WHERE a.status = 'RELEASED'
    UNION ALL
    SELECT 'REFUND_RECONCILIATION', op.public_id, o.id, o.public_id, o.responsible_branch_public_id,
           op.status, op.requested_amount, latest.created_at, CAST(1 AS BIT)
    FROM payment_void_operation op JOIN commerce_order o ON o.public_id = op.order_public_id
    CROSS APPLY (
        SELECT TOP (1) a.status, a.created_at FROM payment_void_attempt a
        WHERE a.void_operation_id = op.id ORDER BY a.generation DESC
    ) latest
    WHERE op.operation_kind = 'REFUND' AND op.status = 'PROCESSING' AND latest.status = 'CREATED'
    UNION ALL
    SELECT 'REVERSAL_EVIDENCE_CONFLICT', f.public_id, o.id, o.public_id, o.responsible_branch_public_id,
           'REVIEW_REQUIRED', COALESCE(a.amount, capture.amount, 0), f.observed_at, CAST(0 AS BIT)
    FROM payment_refund_evidence_conflict f
    JOIN payment p ON p.id = f.payment_id
    JOIN commerce_order o ON o.id = p.order_id
    LEFT JOIN payment_void_attempt a ON a.public_id = f.void_attempt_public_id
        AND EXISTS (SELECT 1 FROM payment_void_operation op WHERE op.id = a.void_operation_id AND op.payment_id = p.id)
    CROSS APPLY (
        SELECT SUM(c.amount) AS amount FROM payment_attempt c WHERE c.payment_id = p.id AND c.status = 'SUCCEEDED'
    ) capture
    WHERE f.resolved_at IS NULL;
