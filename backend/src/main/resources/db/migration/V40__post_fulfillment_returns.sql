CREATE TABLE fulfillment_return_request (
    id BIGINT IDENTITY(1,1) NOT NULL CONSTRAINT PK_fulfillment_return_request PRIMARY KEY,
    public_id UNIQUEIDENTIFIER NOT NULL CONSTRAINT UQ_fulfillment_return_request_public_id UNIQUE,
    order_id BIGINT NOT NULL REFERENCES commerce_order(id),
    fulfillment_id BIGINT NOT NULL REFERENCES pickup_fulfillment(id),
    location_id BIGINT NOT NULL REFERENCES org_location(id),
    actor_account_public_id UNIQUEIDENTIFIER NOT NULL REFERENCES iam_user_account(public_id),
    kind VARCHAR(24) NOT NULL,
    status VARCHAR(16) NOT NULL,
    reason NVARCHAR(500) NOT NULL,
    return_carrier NVARCHAR(64) NULL,
    return_tracking_code NVARCHAR(64) NULL,
    closure_reason VARCHAR(24) NULL,
    entity_version BIGINT NOT NULL CONSTRAINT DF_fulfillment_return_request_version DEFAULT 0,
    created_at DATETIME2(6) NOT NULL,
    approved_at DATETIME2(6) NULL,
    approved_by UNIQUEIDENTIFIER NULL REFERENCES iam_user_account(public_id),
    rejected_at DATETIME2(6) NULL,
    rejected_by UNIQUEIDENTIFIER NULL REFERENCES iam_user_account(public_id),
    cancelled_at DATETIME2(6) NULL,
    cancelled_by UNIQUEIDENTIFIER NULL REFERENCES iam_user_account(public_id),
    expired_at DATETIME2(6) NULL,
    received_at DATETIME2(6) NULL,
    received_by UNIQUEIDENTIFIER NULL REFERENCES iam_user_account(public_id),
    inspected_at DATETIME2(6) NULL,
    inspected_by UNIQUEIDENTIFIER NULL REFERENCES iam_user_account(public_id),
    issued_at DATETIME2(6) NULL,
    issued_by UNIQUEIDENTIFIER NULL REFERENCES iam_user_account(public_id),
    closed_at DATETIME2(6) NULL,
    closed_by UNIQUEIDENTIFIER NULL REFERENCES iam_user_account(public_id),
    CONSTRAINT CK_fulfillment_return_kind CHECK (kind IN ('REFUND_RETURN', 'SIZE_EXCHANGE')),
    CONSTRAINT CK_fulfillment_return_state CHECK (status IN
        ('REQUESTED','APPROVED','RECEIVED','INSPECTED','CLOSED','REJECTED','CANCELLED','EXPIRED')),
    CONSTRAINT CK_fulfillment_return_lifecycle CHECK (
        (status = 'REQUESTED' AND approved_at IS NULL AND rejected_at IS NULL AND cancelled_at IS NULL AND expired_at IS NULL)
        OR (status = 'APPROVED' AND approved_at IS NOT NULL AND approved_by IS NOT NULL AND received_at IS NULL)
        OR (status = 'RECEIVED' AND received_at IS NOT NULL AND received_by IS NOT NULL AND inspected_at IS NULL)
        OR (status = 'INSPECTED' AND inspected_at IS NOT NULL AND inspected_by IS NOT NULL AND closed_at IS NULL)
        OR (status = 'CLOSED' AND inspected_at IS NOT NULL AND inspected_by IS NOT NULL AND closed_at IS NOT NULL)
        OR (status = 'REJECTED' AND approved_at IS NULL AND received_at IS NULL AND rejected_at IS NOT NULL AND rejected_by IS NOT NULL)
        OR (status = 'CANCELLED' AND received_at IS NULL AND cancelled_at IS NOT NULL AND cancelled_by IS NOT NULL)
        OR (status = 'EXPIRED' AND kind = 'SIZE_EXCHANGE' AND approved_at IS NOT NULL AND received_at IS NULL AND expired_at IS NOT NULL)
    ),
    CONSTRAINT CK_fulfillment_return_closure CHECK (
        (status <> 'CLOSED' AND closure_reason IS NULL AND closed_at IS NULL AND issued_at IS NULL AND issued_by IS NULL)
        OR (status = 'CLOSED' AND closure_reason IS NOT NULL AND (
            (kind = 'SIZE_EXCHANGE' AND closure_reason = 'EXCHANGE_ISSUED' AND issued_at IS NOT NULL AND issued_by IS NOT NULL)
            OR (closure_reason = 'REJECTED_DAMAGED' AND issued_at IS NULL AND issued_by IS NULL)
            OR (kind = 'REFUND_RETURN' AND closure_reason IN ('REFUND_COMPLETED','CLOSED_ZERO_REFUND')
                AND issued_at IS NULL AND issued_by IS NULL)
        ))
    )
);

CREATE INDEX IX_fulfillment_return_request_order_status
    ON fulfillment_return_request(order_id, status);

CREATE TABLE fulfillment_return_item (
    id BIGINT IDENTITY(1,1) NOT NULL CONSTRAINT PK_fulfillment_return_item PRIMARY KEY,
    public_id UNIQUEIDENTIFIER NOT NULL CONSTRAINT UQ_fulfillment_return_item_public_id UNIQUE,
    return_request_id BIGINT NOT NULL REFERENCES fulfillment_return_request(id),
    order_item_public_id UNIQUEIDENTIFIER NOT NULL REFERENCES commerce_order_item(public_id),
    quantity BIGINT NOT NULL,
    target_variant_public_id UNIQUEIDENTIFIER NULL REFERENCES catalog_product_variant(public_id),
    exchange_reservation_public_id UNIQUEIDENTIFIER NULL REFERENCES inventory_reservation(public_id),
    restock_quantity BIGINT NULL,
    damaged_customer_quantity BIGINT NULL,
    damaged_merchant_quantity BIGINT NULL,
    approved_refund_quantity BIGINT NULL,
    approved_refund_amount DECIMAL(19,0) NULL,
    CONSTRAINT UQ_fulfillment_return_item_order_item UNIQUE (return_request_id, order_item_public_id),
    CONSTRAINT CK_fulfillment_return_item_quantity CHECK (quantity > 0),
    CONSTRAINT CK_fulfillment_return_item_inspection CHECK (
        (restock_quantity IS NULL AND damaged_customer_quantity IS NULL AND damaged_merchant_quantity IS NULL
            AND approved_refund_quantity IS NULL AND approved_refund_amount IS NULL)
        OR (restock_quantity IS NOT NULL AND damaged_customer_quantity IS NOT NULL AND damaged_merchant_quantity IS NOT NULL
            AND approved_refund_quantity IS NOT NULL AND approved_refund_amount IS NOT NULL
            AND restock_quantity >= 0 AND damaged_customer_quantity >= 0 AND damaged_merchant_quantity >= 0
            AND restock_quantity + damaged_customer_quantity + damaged_merchant_quantity = quantity
            AND approved_refund_quantity BETWEEN 0 AND restock_quantity + damaged_merchant_quantity
            AND approved_refund_amount >= 0 AND (approved_refund_quantity > 0 OR approved_refund_amount = 0))
    )
);

CREATE INDEX IX_fulfillment_return_item_order_item ON fulfillment_return_item(order_item_public_id);
CREATE UNIQUE INDEX UX_fulfillment_return_item_exchange_reservation
    ON fulfillment_return_item(exchange_reservation_public_id) WHERE exchange_reservation_public_id IS NOT NULL;

CREATE TABLE fulfillment_return_command (
    id BIGINT IDENTITY(1,1) NOT NULL CONSTRAINT PK_fulfillment_return_command PRIMARY KEY,
    public_id UNIQUEIDENTIFIER NOT NULL CONSTRAINT UQ_fulfillment_return_command_public_id UNIQUE,
    order_public_id UNIQUEIDENTIFIER NOT NULL REFERENCES commerce_order(public_id),
    return_request_public_id UNIQUEIDENTIFIER NOT NULL REFERENCES fulfillment_return_request(public_id),
    actor_account_public_id UNIQUEIDENTIFIER NOT NULL REFERENCES iam_user_account(public_id),
    idempotency_key NVARCHAR(128) COLLATE Latin1_General_100_BIN2 NOT NULL,
    command_type VARCHAR(24) NOT NULL,
    request_fingerprint VARCHAR(64) NOT NULL,
    created_at DATETIME2(6) NOT NULL,
    CONSTRAINT UQ_fulfillment_return_command_actor_key UNIQUE (actor_account_public_id, idempotency_key),
    CONSTRAINT CK_fulfillment_return_command_type CHECK (command_type IN
        ('CREATE','APPROVE','REJECT','CANCEL','RECEIVE','INSPECT','ISSUE_EXCHANGE')),
    CONSTRAINT CK_fulfillment_return_command_fingerprint CHECK (LEN(request_fingerprint) = 64)
);
