ALTER TABLE inventory_reservation ADD purpose VARCHAR(16) NOT NULL
    CONSTRAINT DF_inventory_reservation_purpose DEFAULT 'CHECKOUT';
GO

ALTER TABLE inventory_reservation DROP CONSTRAINT CK_inventory_reservation_lifecycle_time;
ALTER TABLE inventory_reservation DROP CONSTRAINT CK_inventory_reservation_status;

ALTER TABLE inventory_reservation ADD CONSTRAINT CK_inventory_reservation_status CHECK (
    (purpose = 'CHECKOUT' AND status IN ('ACTIVE','ADOPTED','RELEASED','CONSUMED','EXPIRED','COMMITTED','CANCELLED_RESTORED'))
    OR (purpose = 'EXCHANGE_HOLD' AND status IN ('EXCHANGE_HELD','RELEASED','EXPIRED','CONSUMED'))
);

ALTER TABLE inventory_reservation ADD CONSTRAINT CK_inventory_reservation_lifecycle_time CHECK (
    (purpose = 'CHECKOUT' AND (
        (status = 'ACTIVE' AND adopted_at IS NULL AND released_at IS NULL AND consumed_at IS NULL
            AND expired_at IS NULL AND committed_at IS NULL AND cancelled_restored_at IS NULL)
        OR (status = 'ADOPTED' AND adopted_at IS NOT NULL AND released_at IS NULL AND consumed_at IS NULL
            AND expired_at IS NULL AND committed_at IS NULL AND cancelled_restored_at IS NULL)
        OR (status = 'RELEASED' AND released_at IS NOT NULL AND consumed_at IS NULL
            AND expired_at IS NULL AND committed_at IS NULL AND cancelled_restored_at IS NULL)
        OR (status = 'CONSUMED' AND adopted_at IS NOT NULL AND released_at IS NULL AND consumed_at IS NOT NULL
            AND expired_at IS NULL AND cancelled_restored_at IS NULL)
        OR (status = 'EXPIRED' AND expires_at IS NOT NULL AND released_at IS NULL AND consumed_at IS NULL
            AND expired_at IS NOT NULL AND committed_at IS NULL AND cancelled_restored_at IS NULL)
        OR (status = 'COMMITTED' AND adopted_at IS NOT NULL AND released_at IS NULL AND consumed_at IS NULL
            AND expired_at IS NULL AND committed_at IS NOT NULL AND cancelled_restored_at IS NULL)
        OR (status = 'CANCELLED_RESTORED' AND adopted_at IS NOT NULL AND released_at IS NULL AND consumed_at IS NULL
            AND expired_at IS NULL AND committed_at IS NOT NULL AND cancelled_restored_at IS NOT NULL)
    ))
    OR (purpose = 'EXCHANGE_HOLD' AND expires_at IS NOT NULL AND adopted_at IS NULL
        AND committed_at IS NULL AND cancelled_restored_at IS NULL AND (
            (status = 'EXCHANGE_HELD' AND released_at IS NULL AND expired_at IS NULL AND consumed_at IS NULL)
            OR (status = 'RELEASED' AND released_at IS NOT NULL AND expired_at IS NULL AND consumed_at IS NULL)
            OR (status = 'EXPIRED' AND released_at IS NULL AND expired_at IS NOT NULL AND consumed_at IS NULL)
            OR (status = 'CONSUMED' AND released_at IS NULL AND expired_at IS NULL AND consumed_at IS NOT NULL)
    ))
);

CREATE INDEX IX_inventory_exchange_hold_expiry
    ON inventory_reservation(location_id, expires_at) INCLUDE (public_id)
    WHERE purpose = 'EXCHANGE_HOLD' AND status = 'EXCHANGE_HELD';
