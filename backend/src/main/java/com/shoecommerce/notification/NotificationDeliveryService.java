package com.shoecommerce.notification;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.shoecommerce.notification.InAppNotificationAdapter.DeliveryItem;

@Service
public class NotificationDeliveryService {
    static final int BATCH_SIZE = 50;
    static final Duration LEASE_DURATION = Duration.ofMinutes(2);
    static final int MAX_FAILURES = 5;
    static final Duration BASE_BACKOFF = Duration.ofSeconds(30);
    static final Duration MAX_BACKOFF = Duration.ofMinutes(15);

    private static final Logger LOG = LoggerFactory.getLogger(NotificationDeliveryService.class);

    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final InAppNotificationAdapter adapter;
    private final TransactionTemplate transactions;

    NotificationDeliveryService(JdbcTemplate jdbc, Clock clock, InAppNotificationAdapter adapter,
            PlatformTransactionManager transactionManager) {
        this.jdbc = jdbc;
        this.clock = clock;
        this.adapter = adapter;
        this.transactions = new TransactionTemplate(transactionManager);
    }

    public int processDue() {
        List<DeliveryItem> claimed = claimDue(BATCH_SIZE);
        int processed = 0;
        for (DeliveryItem item : claimed) {
            try {
                adapter.deliver(item);
                if (completeSent(item.id(), item.claimToken())) {
                    processed++;
                }
            } catch (RuntimeException failure) {
                LOG.warn("Notification delivery failed for {}: {}", item.publicId(), failure.getMessage());
                recordFailure(item.id(), item.claimToken());
            }
        }
        return processed;
    }

    List<DeliveryItem> claimDue(int limit) {
        int boundedLimit = Math.max(1, Math.min(limit, BATCH_SIZE));
        UUID token = UUID.randomUUID();
        Instant nowInstant = clock.instant();
        LocalDateTime now = utc(nowInstant);
        LocalDateTime leaseUntil = utc(nowInstant.plus(LEASE_DURATION));
        List<DeliveryItem> claimed = transactions.execute(status -> jdbc.query("""
                ;WITH due AS (
                    SELECT TOP (?) id, public_id, claim_token, failures, delivery_state, next_attempt_at
                    FROM notification_delivery WITH (ROWLOCK, READPAST, UPDLOCK)
                    WHERE (delivery_state IN ('PENDING', 'RETRY_WAIT') AND next_attempt_at <= ?)
                       OR (delivery_state = 'CLAIMED' AND next_attempt_at <= ?)
                    ORDER BY next_attempt_at, id
                )
                UPDATE due
                SET delivery_state = 'CLAIMED',
                    claim_token = ?,
                    next_attempt_at = ?
                OUTPUT inserted.id, inserted.public_id, inserted.claim_token, inserted.failures
                """,
                (rs, row) -> new DeliveryItem(
                        rs.getLong("id"),
                        rs.getObject("public_id", UUID.class),
                        rs.getObject("claim_token", UUID.class),
                        rs.getInt("failures")),
                boundedLimit, now, now, token, leaseUntil));
        return claimed == null ? List.of() : claimed;
    }

    boolean completeSent(long id, UUID claimToken) {
        LocalDateTime now = utc(clock.instant());
        Integer updated = transactions.execute(status -> jdbc.update("""
                UPDATE notification_delivery
                SET delivery_state = 'SENT',
                    claim_token = NULL,
                    next_attempt_at = NULL,
                    sent_at = ?
                WHERE id = ? AND delivery_state = 'CLAIMED' AND claim_token = ?
                """, now, id, claimToken));
        return updated != null && updated == 1;
    }

    boolean recordFailure(long id, UUID claimToken) {
        Instant nowInstant = clock.instant();
        LocalDateTime now = utc(nowInstant);
        Boolean updated = transactions.execute(status -> {
            List<Integer> current = jdbc.query(
                    "SELECT failures FROM notification_delivery WITH (UPDLOCK, ROWLOCK) WHERE id = ? AND delivery_state = 'CLAIMED' AND claim_token = ?",
                    (rs, row) -> rs.getInt("failures"),
                    id, claimToken);
            if (current.isEmpty()) return false;
            int nextFailures = current.getFirst() + 1;
            if (nextFailures >= MAX_FAILURES) {
                return jdbc.update("""
                        UPDATE notification_delivery
                        SET delivery_state = 'FAILED',
                            failures = ?,
                            claim_token = NULL,
                            next_attempt_at = NULL
                        WHERE id = ? AND delivery_state = 'CLAIMED' AND claim_token = ?
                        """, MAX_FAILURES, id, claimToken) == 1;
            }
            LocalDateTime retryAt = utc(nowInstant.plus(backoffDelay(nextFailures)));
            return jdbc.update("""
                    UPDATE notification_delivery
                    SET delivery_state = 'RETRY_WAIT',
                        failures = ?,
                        claim_token = NULL,
                        next_attempt_at = ?
                    WHERE id = ? AND delivery_state = 'CLAIMED' AND claim_token = ?
                    """, nextFailures, retryAt, id, claimToken) == 1;
        });
        return Boolean.TRUE.equals(updated);
    }

    static Duration backoffDelay(int failuresAfterAttempt) {
        int exponent = Math.max(0, Math.min(failuresAfterAttempt - 1, 5));
        Duration delay = BASE_BACKOFF.multipliedBy(1L << exponent);
        return delay.compareTo(MAX_BACKOFF) > 0 ? MAX_BACKOFF : delay;
    }

    private static LocalDateTime utc(Instant instant) {
        return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
    }
}
