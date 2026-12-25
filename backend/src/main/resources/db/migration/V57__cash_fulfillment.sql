ALTER TABLE pickup_fulfillment ADD
    refusal_key NVARCHAR(128) COLLATE Latin1_General_100_BIN2 NULL,
    expired_unpaid BIT NOT NULL CONSTRAINT DF_fulfillment_expired_unpaid DEFAULT 0;
GO

CREATE UNIQUE INDEX UX_fulfillment_refusal_key
    ON pickup_fulfillment(cancelled_by_account_public_id, refusal_key)
    WHERE refusal_key IS NOT NULL;

ALTER TABLE pickup_fulfillment DROP CONSTRAINT CK_pickup_fulfillment_lifecycle_time;
ALTER TABLE pickup_fulfillment ADD
    CONSTRAINT CK_fulfillment_cash_cancel CHECK (
        (refusal_key IS NULL OR (status = 'CANCELLED' AND fulfillment_type = 'DELIVERY'
            AND dispatched_at IS NOT NULL AND LEN(refusal_key) BETWEEN 1 AND 128))
        AND (expired_unpaid = 0 OR (status = 'CANCELLED' AND fulfillment_type = 'PICKUP'
            AND cancelled_by_account_public_id IS NULL))
    ),
    CONSTRAINT CK_pickup_fulfillment_lifecycle_time CHECK (
        (channel = 'POS' AND fulfillment_type = 'PICKUP' AND status = 'HANDED_OVER'
            AND picking_started_at IS NULL AND prepared_at IS NULL AND prepared_by_account_public_id IS NULL
            AND handed_over_at IS NOT NULL AND handed_over_by_account_public_id IS NOT NULL
            AND LEN(handover_idempotency_key) BETWEEN 1 AND 128
            AND cancelled_at IS NULL AND cancelled_by_account_public_id IS NULL)
        OR (channel = 'ONLINE' AND (
            (status = 'PENDING' AND picking_started_at IS NULL AND prepared_at IS NULL
                AND prepared_by_account_public_id IS NULL AND handed_over_at IS NULL
                AND handed_over_by_account_public_id IS NULL AND handover_idempotency_key IS NULL
                AND dispatched_at IS NULL AND dispatched_by_account_public_id IS NULL
                AND dispatch_idempotency_key IS NULL AND delivered_at IS NULL
                AND delivered_by_account_public_id IS NULL AND delivery_idempotency_key IS NULL
                AND cancelled_at IS NULL AND cancelled_by_account_public_id IS NULL)
            OR (status = 'PICKING' AND picking_started_at IS NOT NULL AND prepared_at IS NULL
                AND prepared_by_account_public_id IS NULL AND handed_over_at IS NULL
                AND dispatched_at IS NULL AND delivered_at IS NULL
                AND cancelled_at IS NULL AND cancelled_by_account_public_id IS NULL)
            OR (status = 'PREPARED' AND picking_started_at IS NOT NULL AND prepared_at IS NOT NULL
                AND prepared_by_account_public_id IS NOT NULL AND handed_over_at IS NULL
                AND dispatched_at IS NULL AND delivered_at IS NULL
                AND cancelled_at IS NULL AND cancelled_by_account_public_id IS NULL)
            OR (fulfillment_type = 'PICKUP' AND status = 'HANDED_OVER'
                AND picking_started_at IS NOT NULL AND prepared_at IS NOT NULL
                AND prepared_by_account_public_id IS NOT NULL AND handed_over_at IS NOT NULL
                AND handed_over_by_account_public_id IS NOT NULL AND LEN(handover_idempotency_key) BETWEEN 1 AND 128
                AND cancelled_at IS NULL AND cancelled_by_account_public_id IS NULL)
            OR (fulfillment_type = 'DELIVERY' AND status = 'OUT_FOR_DELIVERY'
                AND picking_started_at IS NOT NULL AND prepared_at IS NOT NULL
                AND prepared_by_account_public_id IS NOT NULL AND dispatched_at IS NOT NULL
                AND dispatched_by_account_public_id IS NOT NULL AND LEN(dispatch_idempotency_key) BETWEEN 1 AND 128
                AND delivered_at IS NULL AND delivered_by_account_public_id IS NULL
                AND delivery_idempotency_key IS NULL AND cancelled_at IS NULL
                AND cancelled_by_account_public_id IS NULL)
            OR (fulfillment_type = 'DELIVERY' AND status = 'DELIVERED'
                AND picking_started_at IS NOT NULL AND prepared_at IS NOT NULL
                AND prepared_by_account_public_id IS NOT NULL AND dispatched_at IS NOT NULL
                AND dispatched_by_account_public_id IS NOT NULL AND LEN(dispatch_idempotency_key) BETWEEN 1 AND 128
                AND delivered_at IS NOT NULL AND delivered_by_account_public_id IS NOT NULL
                AND LEN(delivery_idempotency_key) BETWEEN 1 AND 128
                AND cancelled_at IS NULL AND cancelled_by_account_public_id IS NULL)
            OR (status = 'CANCELLED' AND handed_over_at IS NULL
                AND delivered_at IS NULL AND cancelled_at IS NOT NULL
                AND (cancelled_by_account_public_id IS NOT NULL OR expired_unpaid = 1)
                AND (dispatched_at IS NULL OR (refusal_key IS NOT NULL
                    AND prepared_at IS NOT NULL AND dispatched_by_account_public_id IS NOT NULL
                    AND dispatch_idempotency_key IS NOT NULL AND LEN(dispatch_idempotency_key) BETWEEN 1 AND 128
                    AND delivered_by_account_public_id IS NULL AND delivery_idempotency_key IS NULL))
                AND ((picking_started_at IS NULL AND prepared_at IS NULL AND prepared_by_account_public_id IS NULL)
                  OR (picking_started_at IS NOT NULL AND prepared_at IS NULL AND prepared_by_account_public_id IS NULL)
                  OR (picking_started_at IS NOT NULL AND prepared_at IS NOT NULL AND prepared_by_account_public_id IS NOT NULL)))
        ))
    );
