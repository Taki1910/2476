CREATE INDEX IX_commerce_order_status_created
    ON commerce_order(status, created_at);

CREATE INDEX IX_commerce_order_item_location_order
    ON commerce_order_item(location_public_id, order_id);

CREATE INDEX IX_inventory_balance_location_variant
    ON inventory_balance(location_id, variant_id) INCLUDE (on_hand, reserved);

CREATE INDEX IX_payment_attempt_payment_status
    ON payment_attempt(payment_id, status) INCLUDE (resolved_at);

CREATE INDEX IX_audit_event_resource_action
    ON audit_event(resource_type, resource_public_id, action) INCLUDE (occurred_at);
