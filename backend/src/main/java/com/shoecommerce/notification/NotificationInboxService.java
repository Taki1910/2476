package com.shoecommerce.notification;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.shoecommerce.identity.AuthorizationPolicy;
import com.shoecommerce.identity.PermissionCode;
import com.shoecommerce.identity.SessionPrincipal;
import com.shoecommerce.platform.api.InvalidRequestException;
import com.shoecommerce.platform.api.ResourceNotFoundException;

@Service
public class NotificationInboxService {
    private static final int MAX_PAGE_SIZE = 50;
    private static final int MAX_PAGE_NUMBER = 100_000;

    private final JdbcTemplate jdbc;
    private final AuthorizationPolicy authorization;
    private final Clock clock;

    public NotificationInboxService(JdbcTemplate jdbc, AuthorizationPolicy authorization, Clock clock) {
        this.jdbc = jdbc;
        this.authorization = authorization;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public NotificationPage page(SessionPrincipal actor, int page, int size) {
        authorization.requirePermission(actor, PermissionCode.ORDER_PLACE);
        if (page < 0 || page > MAX_PAGE_NUMBER || size < 1 || size > MAX_PAGE_SIZE) {
            throw new InvalidRequestException("INVALID_NOTIFICATION_PAGE",
                    "Page must be between 0 and 100000 and size must be between 1 and 50.");
        }
        long offset = (long) page * size;
        List<OrderNotificationView> rows = jdbc.query("""
                SELECT public_id, order_public_id, event_type, created_at, read_at
                FROM notification_delivery
                WHERE recipient_public_id = ? AND delivery_state = 'SENT'
                ORDER BY id DESC
                OFFSET ? ROWS FETCH NEXT ? ROWS ONLY
                """,
                (rs, row) -> {
                    UUID orderId = rs.getObject("order_public_id", UUID.class);
                    return new OrderNotificationView(
                            rs.getObject("public_id", UUID.class),
                            orderId,
                            orderReference(orderId),
                            rs.getString("event_type"),
                            toUtcInstant(rs.getObject("created_at", LocalDateTime.class)),
                            toUtcInstant(rs.getObject("read_at", LocalDateTime.class)));
                },
                actor.publicId(), offset, size + 1);
        boolean hasNext = rows.size() > size;
        List<OrderNotificationView> items = hasNext ? List.copyOf(rows.subList(0, size)) : List.copyOf(rows);
        return new NotificationPage(items, page, size, hasNext, countUnread(actor.publicId()));
    }

    @Transactional(readOnly = true)
    public UnreadCountView unreadCount(SessionPrincipal actor) {
        authorization.requirePermission(actor, PermissionCode.ORDER_PLACE);
        return new UnreadCountView(countUnread(actor.publicId()));
    }

    @Transactional
    public UnreadCountView markRead(SessionPrincipal actor, UUID notificationId) {
        authorization.requirePermission(actor, PermissionCode.ORDER_PLACE);
        LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
        int updated = jdbc.update("""
                UPDATE notification_delivery
                SET read_at = COALESCE(read_at, ?)
                WHERE public_id = ? AND recipient_public_id = ? AND delivery_state = 'SENT'
                """, now, notificationId, actor.publicId());
        if (updated == 0) {
            throw new ResourceNotFoundException("NOTIFICATION_NOT_FOUND", "Notification not found.");
        }
        return new UnreadCountView(countUnread(actor.publicId()));
    }

    private long countUnread(UUID recipientId) {
        Long count = jdbc.queryForObject("""
                SELECT COUNT(*)
                FROM notification_delivery
                WHERE recipient_public_id = ? AND delivery_state = 'SENT' AND read_at IS NULL
                """, Long.class, recipientId);
        return count == null ? 0L : count;
    }

    private static Instant toUtcInstant(LocalDateTime timestamp) {
        return timestamp == null ? null : timestamp.toInstant(ZoneOffset.UTC);
    }

    private static String orderReference(UUID orderId) {
        return "SC-" + orderId.toString().substring(0, 8).toUpperCase(Locale.ROOT);
    }

    public record OrderNotificationView(UUID id, UUID orderId, String orderReference, String type,
            Instant createdAt, Instant readAt) { }

    public record NotificationPage(List<OrderNotificationView> items, int page, int size, boolean hasNext,
            long unreadCount) { }

    public record UnreadCountView(long unreadCount) { }
}
