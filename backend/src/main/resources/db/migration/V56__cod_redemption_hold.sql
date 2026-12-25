-- COD holds have no payment deadline. Settlement redeems them, cancellation or refusal releases them.
ALTER TABLE promotion_redemption ALTER COLUMN hold_expires_at DATETIME2(6) NULL;
