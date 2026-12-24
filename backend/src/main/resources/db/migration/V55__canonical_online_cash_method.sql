-- Java Enum.valueOf requires exact case. SQL Server also pads string comparisons.
ALTER TABLE commerce_order WITH CHECK ADD CONSTRAINT CK_commerce_order_cash_method_canonical CHECK (
    online_cash_method IS NULL OR
    (online_cash_method COLLATE Latin1_General_100_BIN2 = 'COD' AND DATALENGTH(online_cash_method) = 3) OR
    (online_cash_method COLLATE Latin1_General_100_BIN2 = 'PAY_AT_PICKUP' AND DATALENGTH(online_cash_method) = 13)
);
