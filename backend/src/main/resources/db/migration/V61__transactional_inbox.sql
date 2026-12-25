CREATE TABLE notification_delivery (
    id BIGINT IDENTITY(1,1) NOT NULL PRIMARY KEY,
    public_id UNIQUEIDENTIFIER NOT NULL UNIQUE,
    recipient_public_id UNIQUEIDENTIFIER NOT NULL REFERENCES iam_user_account(public_id),
    order_public_id UNIQUEIDENTIFIER NOT NULL REFERENCES commerce_order(public_id),
    source_public_id UNIQUEIDENTIFIER NOT NULL,
    event_type VARCHAR(32) NOT NULL,
    channel VARCHAR(16) NOT NULL DEFAULT 'IN_APP',
    template_version SMALLINT NOT NULL DEFAULT 1,
    delivery_state VARCHAR(12) NOT NULL DEFAULT 'PENDING',
    created_at DATETIME2(6) NOT NULL,
    next_attempt_at DATETIME2(6) NULL,
    claim_token UNIQUEIDENTIFIER NULL,
    failures SMALLINT NOT NULL DEFAULT 0,
    sent_at DATETIME2(6) NULL,
    read_at DATETIME2(6) NULL,
    CONSTRAINT UQ_notification_source UNIQUE(order_public_id,event_type,source_public_id,channel),
    CONSTRAINT CK_notification_channel CHECK (channel='IN_APP' AND template_version=1),
    CONSTRAINT CK_notification_event CHECK (event_type IN (
        'ORDER_CONFIRMED','PAYMENT_RECEIVED','READY_FOR_PICKUP','OUT_FOR_DELIVERY','DELIVERED',
        'PICKED_UP','ORDER_CANCELLED','RETURN_REQUESTED','RETURN_APPROVED','RETURN_REJECTED',
        'RETURN_RECEIVED','RETURN_INSPECTED','RETURN_CANCELLED','EXCHANGE_ISSUED','EXCHANGE_EXPIRED','REFUND_COMPLETED')),
    CONSTRAINT CK_notification_delivery CHECK (
        failures BETWEEN 0 AND 5 AND (read_at IS NULL OR sent_at IS NOT NULL)
        AND ((delivery_state IN ('PENDING','RETRY_WAIT') AND claim_token IS NULL AND next_attempt_at IS NOT NULL AND sent_at IS NULL)
          OR (delivery_state='CLAIMED' AND claim_token IS NOT NULL AND next_attempt_at IS NOT NULL AND sent_at IS NULL)
          OR (delivery_state='FAILED' AND claim_token IS NULL AND next_attempt_at IS NULL AND sent_at IS NULL)
          OR (delivery_state='SENT' AND claim_token IS NULL AND next_attempt_at IS NULL AND sent_at IS NOT NULL)))
);
CREATE INDEX IX_notification_due ON notification_delivery(next_attempt_at,id)
    INCLUDE (recipient_public_id) WHERE next_attempt_at IS NOT NULL;
CREATE INDEX IX_notification_inbox ON notification_delivery(recipient_public_id,delivery_state,id DESC)
    INCLUDE (read_at,public_id,order_public_id,event_type,created_at);
