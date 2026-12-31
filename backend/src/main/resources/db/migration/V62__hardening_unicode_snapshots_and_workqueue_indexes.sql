ALTER TABLE pricing_cart_quote_line ALTER COLUMN color NVARCHAR(64) NOT NULL;
ALTER TABLE commerce_order_item ALTER COLUMN color_snapshot NVARCHAR(64) NULL;

CREATE INDEX IX_pickup_fulfillment_location_status
    ON pickup_fulfillment(location_id, status, created_at);

CREATE INDEX IX_commerce_order_owner_created
    ON commerce_order(owner_account_public_id, created_at);

CREATE INDEX IX_fulfillment_return_request_location_status
    ON fulfillment_return_request(location_id, status, created_at);
