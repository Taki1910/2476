package com.shoecommerce.fulfillment;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import com.shoecommerce.audit.AuditWriter;
import com.shoecommerce.notification.NotificationIntents;
import com.shoecommerce.inventory.ExchangeInventoryService;
import com.shoecommerce.order.CustomerOrder;
import com.shoecommerce.order.CustomerOrderRepository;

@Service
public class ExchangeHoldExpiryService {
    private final JdbcTemplate jdbc;
    private final CustomerOrderRepository orders;
    private final PickupFulfillmentRepository fulfillments;
    private final ExchangeInventoryService inventory;
    private final AuditWriter audit;
    private final NotificationIntents intents;
    private final Clock clock;
    private final TransactionTemplate transaction;

    ExchangeHoldExpiryService(JdbcTemplate jdbc, CustomerOrderRepository orders, PickupFulfillmentRepository fulfillments,
            ExchangeInventoryService inventory, AuditWriter audit, Clock clock, PlatformTransactionManager manager,
            NotificationIntents intents) {
        this.jdbc = jdbc;
        this.orders = orders;
        this.fulfillments = fulfillments;
        this.inventory = inventory;
        this.audit = audit;
        this.intents = intents;
        this.clock = clock;
        transaction = new TransactionTemplate(manager);
        transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Transactional(propagation = Propagation.NEVER)
    public void expireForLocation(UUID locationId) {
        expire(" AND l.public_id = ?", locationId);
    }

    @Transactional(propagation = Propagation.NEVER)
    public void expireForStock(UUID variantId, UUID locationId) {
        expire(" AND ritem.target_variant_public_id = ? AND l.public_id = ?", variantId, locationId);
    }

    @Transactional(propagation = Propagation.NEVER)
    public void expireForStock(List<UUID> variantIds, UUID locationId) {
        if (variantIds.isEmpty()) return;
        var keys = new ArrayList<Object>(variantIds);
        keys.add(locationId);
        expire(variantScope(variantIds.size()) + " AND l.public_id = ?", keys.toArray());
    }

    @Transactional(propagation = Propagation.NEVER)
    public void expireForVariants(List<UUID> variantIds) {
        if (!variantIds.isEmpty()) {
            expire(variantScope(variantIds.size()), variantIds.toArray());
        }
    }

    private static String variantScope(int count) {
        return " AND ritem.target_variant_public_id IN (" + String.join(",", Collections.nCopies(count, "?")) + ")";
    }

    @Transactional(propagation = Propagation.NEVER)
    public void expireForProduct(UUID productId) {
        if (productId == null) expire("");
        else expire("""
                AND EXISTS (SELECT 1 FROM catalog_product_variant v JOIN catalog_product p ON p.id = v.product_id
                    WHERE v.public_id = ritem.target_variant_public_id AND p.public_id = ?)
                """, productId);
    }

    private void expire(String scope, Object... keys) {
        var args = new ArrayList<Object>(keys.length + 1);
        args.add(LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC));
        args.addAll(Arrays.asList(keys));
        List<DueExchange> due = jdbc.query("""
                SELECT o.public_id, r.public_id FROM fulfillment_return_request r WITH (READPAST, READCOMMITTEDLOCK)
                JOIN fulfillment_return_item ritem ON ritem.return_request_id = r.id
                JOIN inventory_reservation h ON h.public_id = ritem.exchange_reservation_public_id
                JOIN commerce_order o ON o.id = r.order_id JOIN org_location l ON l.id = r.location_id
                WHERE r.kind = 'SIZE_EXCHANGE' AND r.status = 'APPROVED'
                    AND h.purpose = 'EXCHANGE_HOLD' AND h.status = 'EXCHANGE_HELD' AND h.expires_at <= ?
                """ + scope + " ORDER BY o.id, r.id", (rs, row) -> new DueExchange(rs.getObject(1, UUID.class),
                rs.getObject(2, UUID.class)), args.toArray());
        for (DueExchange candidate : due) transaction.executeWithoutResult(status -> expire(candidate));
    }

    private void expire(DueExchange candidate) {
        var order = orders.findLockedByPublicId(candidate.orderId()).orElseThrow();
        var fulfillment = fulfillments.findLockedByOrder(order).orElseThrow();
        expireLocked(order.paymentFacts(), fulfillment, candidate.returnId());
    }

    // Receipt already holds the order, fulfillment and return. The scanner takes these locks in the same order.
    boolean expireLocked(CustomerOrder.PaymentFacts facts, PickupFulfillment fulfillment, UUID returnId) {
        var holds = jdbc.query("""
                SELECT i.exchange_reservation_public_id, i.target_variant_public_id, i.quantity
                FROM fulfillment_return_request r WITH (UPDLOCK, ROWLOCK)
                JOIN fulfillment_return_item i ON i.return_request_id = r.id
                JOIN commerce_order o ON o.id = r.order_id JOIN pickup_fulfillment f ON f.id = r.fulfillment_id
                WHERE r.public_id = ? AND o.public_id = ? AND f.public_id = ? AND r.location_id = f.location_id
                    AND r.kind = 'SIZE_EXCHANGE' AND r.status = 'APPROVED'
                """, (rs, row) -> new Hold(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getLong(3)),
                returnId, facts.orderId(), fulfillment.publicId());
        if (holds.isEmpty()) return false;
        Hold hold = holds.getFirst();
        if (hold.id() == null) throw new IllegalStateException("Approved exchange is missing its reservation.");
        if (!inventory.release(hold.id(), facts.ownerAccountId(), hold.variantId(), fulfillment.location(),
                hold.quantity(), clock.instant(), true)) return false;
        if (jdbc.update("""
                UPDATE fulfillment_return_request SET status = 'EXPIRED', expired_at = ?, entity_version = entity_version + 1
                WHERE public_id = ? AND kind = 'SIZE_EXCHANGE' AND status = 'APPROVED'
                """, LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC), returnId) != 1) {
            throw new IllegalStateException("Exchange can no longer expire.");
        }
        audit.appendSystem("EXCHANGE_HOLD_EXPIRED", "RETURN_REQUEST", returnId,
                fulfillment.branch().id(), fulfillment.location().id(), Map.of("orderId", facts.orderId()));
        intents.record(facts.orderId(), "EXCHANGE_EXPIRED", returnId);
        return true;
    }

    private record DueExchange(UUID orderId, UUID returnId) { }
    private record Hold(UUID id, UUID variantId, long quantity) { }
}
