-- NULL preserves existing prepaid online orders and the separate POS tender.
ALTER TABLE commerce_order ADD online_cash_method VARCHAR(16) NULL;
GO
ALTER TABLE commerce_order ADD CONSTRAINT CK_commerce_order_online_cash_method CHECK (
    online_cash_method IS NULL OR (
        channel = 'ONLINE' AND cart_quote_public_id IS NOT NULL AND (
            (online_cash_method = 'COD' AND shipping_rule_public_id IS NOT NULL) OR
            (online_cash_method = 'PAY_AT_PICKUP' AND shipping_rule_public_id IS NULL)
        )
    )
);

CREATE INDEX IX_commerce_order_pending_cash_owner ON commerce_order(owner_account_public_id, status)
    WHERE online_cash_method IS NOT NULL;
