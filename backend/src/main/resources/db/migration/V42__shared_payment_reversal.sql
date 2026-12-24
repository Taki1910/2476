ALTER TABLE payment_void_operation ADD
    operation_kind VARCHAR(16) NOT NULL CONSTRAINT DF_payment_void_operation_kind DEFAULT 'VOID',
    return_request_public_id UNIQUEIDENTIFIER NULL;
ALTER TABLE payment_void_attempt ADD
    transaction_type VARCHAR(2) NOT NULL CONSTRAINT DF_payment_void_attempt_tx_type DEFAULT '02',
    dispatch_claimed_at DATETIME2(7) NULL;
ALTER TABLE payment_void_allocation ADD quantity BIGINT NULL;
GO

ALTER TABLE payment_void_operation ADD
    CONSTRAINT FK_payment_void_operation_return FOREIGN KEY (return_request_public_id)
        REFERENCES fulfillment_return_request(public_id),
    CONSTRAINT CK_payment_void_operation_kind_return CHECK (
        (operation_kind = 'VOID' AND return_request_public_id IS NULL)
        OR (operation_kind = 'REFUND' AND return_request_public_id IS NOT NULL)
    );
CREATE UNIQUE INDEX UX_payment_void_operation_order_void ON payment_void_operation(order_public_id)
    WHERE operation_kind = 'VOID';
CREATE UNIQUE INDEX UX_payment_void_operation_payment_void ON payment_void_operation(payment_id)
    WHERE operation_kind = 'VOID';
CREATE UNIQUE INDEX UX_payment_void_operation_return_request ON payment_void_operation(return_request_public_id)
    WHERE return_request_public_id IS NOT NULL;
ALTER TABLE payment_void_operation DROP CONSTRAINT UQ_payment_void_operation_payment, UQ_payment_void_operation_order;

ALTER TABLE payment_void_attempt ADD CONSTRAINT CK_payment_void_attempt_tx_type CHECK (transaction_type IN ('02', '03'));
ALTER TABLE payment_void_allocation ADD CONSTRAINT CK_payment_void_allocation_quantity CHECK (
    (component_type = 'SHIPPING' AND quantity IS NULL)
    OR (component_type = 'ORDER_ITEM' AND (quantity IS NULL OR quantity > 0))
);
DROP INDEX IX_payment_void_allocation_capacity ON payment_void_allocation;
CREATE INDEX IX_payment_void_allocation_capacity ON payment_void_allocation(component_public_id, status)
    INCLUDE(amount, quantity);
