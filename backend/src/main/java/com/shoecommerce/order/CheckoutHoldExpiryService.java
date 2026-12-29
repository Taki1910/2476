package com.shoecommerce.order;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import com.shoecommerce.inventory.InventoryReservationService;
import com.shoecommerce.notification.NotificationIntents;
import com.shoecommerce.fulfillment.ExchangeHoldExpiryService;
import com.shoecommerce.fulfillment.PickupFulfillmentService;
import com.shoecommerce.payment.PaymentAttemptService;
import com.shoecommerce.promotion.PromotionService;

@Service
public class CheckoutHoldExpiryService {
    private final CustomerOrderRepository orders;
    private final InventoryReservationService reservations;
    private final PaymentAttemptService payments;
    private final Clock clock;
    private final TransactionTemplate transaction;
    private final PromotionService promotions;
    private final JdbcTemplate jdbc;
    private final ExchangeHoldExpiryService exchangeExpiry;
    private final PickupFulfillmentService fulfillments;
    private final NotificationIntents intents;

    public CheckoutHoldExpiryService(CustomerOrderRepository orders, InventoryReservationService reservations,
            PaymentAttemptService payments, Clock clock, PlatformTransactionManager transactionManager,
            PromotionService promotions, JdbcTemplate jdbc, ExchangeHoldExpiryService exchangeExpiry,
            PickupFulfillmentService fulfillments, NotificationIntents intents) {
        this.orders = orders; this.reservations = reservations; this.payments = payments; this.clock = clock;
        transaction = new TransactionTemplate(transactionManager);
        transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.promotions=promotions;
        this.jdbc = jdbc;
        this.exchangeExpiry = exchangeExpiry;
        this.fulfillments = fulfillments;
        this.intents = intents;
    }

    void expirePickupsForOwner(UUID ownerId) {
        Instant now = clock.instant();
        expire(orders.findExpiredPickupIds(ownerId, now), now);
    }

    public boolean expireStaffPickups(long accountId, UUID orderId, UUID fulfillmentId, boolean preparedOnly) {
        Instant now = clock.instant();
        var params = new java.util.ArrayList<Object>();
        params.add(accountId);
        params.add(LocalDateTime.ofInstant(now, ZoneOffset.UTC));
        String filter = preparedOnly ? " AND f.status = 'PREPARED'" : "";
        if (orderId != null) {
            filter += " AND o.public_id = ?";
            params.add(orderId);
        }
        if (fulfillmentId != null) {
            filter += " AND f.public_id = ?";
            params.add(fulfillmentId);
        }
        var due = jdbc.query("""
                SELECT DISTINCT o.public_id FROM commerce_order o
                JOIN pickup_fulfillment f ON f.order_id = o.id
                JOIN org_location l ON l.id = f.location_id AND l.enabled = 1
                JOIN org_branch b ON b.id = f.branch_id AND b.enabled = 1
                JOIN iam_staff_assignment a ON a.branch_id = b.id AND a.location_id = l.id
                    AND a.active = 1 AND a.account_id = ?
                JOIN commerce_order_item i ON i.order_id = o.id AND i.location_public_id = l.public_id
                JOIN inventory_reservation r ON r.public_id = i.reservation_public_id
                WHERE o.status = 'PENDING_PAYMENT' AND o.online_cash_method = 'PAY_AT_PICKUP'
                  AND o.responsible_branch_public_id = b.public_id
                  AND r.status = 'ADOPTED' AND r.expires_at <= ?
                """ + filter + " ORDER BY o.public_id",
                (row, index) -> row.getObject("public_id", UUID.class), params.toArray());
        return expire(due, now);
    }

    public void expireForVariant(UUID variantId) {
        expireForVariants(List.of(variantId));
    }

    public void expireForVariants(List<UUID> variantIds) {
        if (variantIds.isEmpty()) return;
        Instant now = clock.instant();
        expire(orders.findExpiredCheckoutOrderIds(variantIds, now), now);
        exchangeExpiry.expireForVariants(variantIds);
    }

    public void expireRelevant(UUID productId) {
        Instant now = clock.instant();
        LocalDateTime databaseNow = LocalDateTime.ofInstant(now, ZoneOffset.UTC);
        String productFilter = productId == null ? "" : " AND products.public_id = ?";
        Object[] parameters = productId == null
                ? new Object[] { databaseNow }
                : new Object[] { databaseNow, productId };
        List<UUID> orderIds = jdbc.query("""
                SELECT DISTINCT orders.public_id
                FROM commerce_order orders WITH (READPAST)
                JOIN commerce_order_item items WITH (READPAST) ON items.order_id = orders.id
                JOIN inventory_reservation reservations WITH (READPAST)
                     ON reservations.public_id = items.reservation_public_id
                JOIN catalog_product_variant variants WITH (READPAST)
                     ON variants.public_id = items.variant_public_id
                JOIN catalog_product products WITH (READPAST) ON products.id = variants.product_id
                WHERE orders.status = 'PENDING_PAYMENT'
                  AND (orders.price_quote_public_id IS NOT NULL OR orders.cart_quote_public_id IS NOT NULL)
                  AND reservations.status = 'ADOPTED'
                  AND reservations.expires_at <= ?
                """ + productFilter + " ORDER BY orders.public_id",
                (row, index) -> row.getObject("public_id", UUID.class), parameters);
        expire(orderIds, now);
        exchangeExpiry.expireForProduct(productId);
    }

    private boolean expire(List<UUID> orderIds, Instant now) {
        boolean expired = false;
        for (UUID orderId : orderIds) {
            expired |= Boolean.TRUE.equals(transaction.execute(status -> {
                CustomerOrder order = orders.findLockedByPublicId(orderId).orElseThrow();
                if (!order.pendingPayment()) return false;
                if (order.onlinePaymentMethod() == OnlinePaymentMethod.PAY_AT_PICKUP) {
                    fulfillments.expireUnpaid(order, now);
                } else {
                    payments.expirePendingForOrder(orderId, now);
                }
                promotions.lockUsage(orderId);
                promotions.release(orderId, now);
                reservations.expireAdoptedForOrder(order.paymentFacts().reservationIds(), now);
                order.expire(now);
                intents.record(orderId, "ORDER_CANCELLED", orderId);
                return true;
            }));
        }
        return expired;
    }
}
