package com.shoecommerce.notification;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class NotificationIntents {
    private final JdbcTemplate jdbc;
    private final Clock clock;

    public NotificationIntents(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void record(UUID orderId, String type, UUID sourceId) {
        var now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
        jdbc.update("""
                INSERT INTO notification_delivery(public_id, recipient_public_id, order_public_id,
                    event_type, source_public_id, created_at, next_attempt_at)
                SELECT NEWID(), o.owner_account_public_id, o.public_id, ?, ?, ?, ?
                FROM commerce_order o
                WHERE o.public_id=? AND o.channel='ONLINE' AND o.owner_account_public_id IS NOT NULL
                  AND NOT EXISTS (SELECT 1 FROM notification_delivery WITH (UPDLOCK,HOLDLOCK)
                    WHERE order_public_id=? AND event_type=? AND source_public_id=? AND channel='IN_APP')
                """, type, sourceId, now, now, orderId, orderId, type, sourceId);
    }
}
