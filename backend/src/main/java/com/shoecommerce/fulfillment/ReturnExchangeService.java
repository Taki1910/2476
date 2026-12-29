package com.shoecommerce.fulfillment;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.shoecommerce.audit.AuditWriter;
import com.shoecommerce.catalog.ProductVariantRepository;
import com.shoecommerce.fulfillment.ReturnRequestService.InspectionLine;
import com.shoecommerce.fulfillment.ReturnRequestService.Kind;
import com.shoecommerce.fulfillment.ReturnRequestService.ReturnState;
import com.shoecommerce.identity.AuthorizationPolicy;
import com.shoecommerce.identity.PermissionCode;
import com.shoecommerce.identity.SessionPrincipal;
import com.shoecommerce.inventory.ExchangeInventoryService;
import com.shoecommerce.inventory.InventoryBalanceRepository;
import com.shoecommerce.inventory.StockMovement;
import com.shoecommerce.inventory.StockMovementRepository;
import com.shoecommerce.notification.NotificationIntents;
import com.shoecommerce.order.CustomerOrder;
import com.shoecommerce.platform.api.BusinessConflictException;

@Component
class ReturnExchangeService {
    private record ExchangeItem(UUID id, UUID orderItemId, UUID targetId, long quantity, UUID holdId, Long damagedCustomer) { }
    private record ExchangeContext(CustomerOrder.PaymentFacts facts, PickupFulfillment fulfillment, String status) { }

    private final JdbcTemplate jdbc;
    private final ProductVariantRepository variants;
    private final InventoryBalanceRepository balances;
    private final StockMovementRepository movements;
    private final AuthorizationPolicy authorization;
    private final AuditWriter audit;
    private final NotificationIntents intents;
    private final Clock clock;
    private final ExchangeInventoryService exchangeInventory;
    private final ExchangeHoldExpiryService exchangeExpiry;
    private final ReturnCommandSupport support;

    ReturnExchangeService(JdbcTemplate jdbc, ProductVariantRepository variants, InventoryBalanceRepository balances,
            StockMovementRepository movements, AuthorizationPolicy authorization, AuditWriter audit,
            NotificationIntents intents, Clock clock, ExchangeInventoryService exchangeInventory,
            ExchangeHoldExpiryService exchangeExpiry, ReturnCommandSupport support) {
        this.jdbc = jdbc;
        this.variants = variants;
        this.balances = balances;
        this.movements = movements;
        this.authorization = authorization;
        this.audit = audit;
        this.intents = intents;
        this.clock = clock;
        this.exchangeInventory = exchangeInventory;
        this.exchangeExpiry = exchangeExpiry;
        this.support = support;
    }

    String expireForTransition(SessionPrincipal actor, UUID orderId, UUID returnId, String idempotencyKey) {
        String key = ReturnCommandSupport.key(idempotencyKey);
        authorization.requirePermission(actor, PermissionCode.FULFILL_ORDER);
        UUID locationId = jdbc.query("""
                SELECT l.public_id FROM fulfillment_return_request r JOIN commerce_order o ON o.id = r.order_id
                JOIN org_location l ON l.id = r.location_id WHERE o.public_id = ? AND r.public_id = ? AND r.kind = 'SIZE_EXCHANGE'
                """, (rs, row) -> rs.getObject(1, UUID.class), orderId, returnId).stream().findFirst()
                .orElseThrow(ReturnCommandSupport::returnNotFound);
        support.requireStaff(actor, locationId);
        exchangeExpiry.expireForLocation(locationId);
        return key;
    }

    ReturnState inspect(SessionPrincipal actor, UUID orderId, UUID returnId, String idempotencyKey, InspectionLine line) {
        String key = ReturnCommandSupport.key(idempotencyKey);
        if (line == null) throw ReturnCommandSupport.invalidInspection("Supply the exchange inspection quantities.");
        ReturnCommandSupport.validateInspection(List.of(line));
        String fingerprint = ReturnCommandSupport.digest("INSPECT_EXCHANGE|" + orderId + "|" + returnId + "|" + line);
        var context = lockExchange(actor, orderId, returnId);
        boolean rejected = line.damagedCustomer() > 0;
        String status = rejected ? "CLOSED" : "INSPECTED";
        if (support.replay(actor, key, "INSPECT", fingerprint) != null) return new ReturnState(returnId, status);
        if (!"RECEIVED".equals(context.status())) {
            throw ReturnCommandSupport.conflict("RETURN_STATE_CONFLICT", "The exchange must be received before inspection.");
        }
        var item = exchangeItem(returnId);
        long quantity = item.quantity();
        if (!item.id().equals(line.returnItemId()) || line.restock() > quantity
                || line.damagedCustomer() > quantity - line.restock()
                || line.damagedMerchant() != quantity - line.restock() - line.damagedCustomer()
                || (rejected && line.damagedCustomer() != quantity)) {
            throw ReturnCommandSupport.invalidInspection("Inspect the entire exchange item. Customer damage cannot be mixed with other dispositions.");
        }

        Instant now = clock.instant();
        var fulfillment = context.fulfillment();
        var facts = context.facts();
        if (rejected) {
            exchangeInventory.release(item.holdId(), facts.ownerAccountId(), item.targetId(), fulfillment.location(), quantity, now, false);
        } else {
            exchangeInventory.verifyHeld(item.holdId(), facts.ownerAccountId(), item.targetId(), fulfillment.location(), quantity);
            if (line.restock() > 0) {
                var original = facts.items().stream().filter(orderItem -> orderItem.orderItemId().equals(item.orderItemId()))
                        .findFirst().orElseThrow();
                var variant = variants.findByPublicId(original.variantId()).orElseThrow();
                var balance = balances.findLockedByVariantAndLocation(variant, fulfillment.location())
                        .orElseThrow(ReturnCommandSupport::missingBalance);
                balance.receive(line.restock(), now);
                movements.save(StockMovement.returnRestock(returnId, item.id(), orderId, actor.publicId(), balance, line.restock(), now));
            }
        }

        int changedItem = jdbc.update("""
                UPDATE fulfillment_return_item SET restock_quantity = ?, damaged_customer_quantity = ?,
                    damaged_merchant_quantity = ?, approved_refund_quantity = 0, approved_refund_amount = 0
                WHERE public_id = ? AND approved_refund_quantity IS NULL
                """, line.restock(), line.damagedCustomer(), line.damagedMerchant(), item.id());
        LocalDateTime at = LocalDateTime.ofInstant(now, ZoneOffset.UTC);
        int changedReturn = jdbc.update("""
                UPDATE fulfillment_return_request SET status = ?, inspected_at = ?, inspected_by = ?,
                    closed_at = ?, closed_by = ?, closure_reason = ?, entity_version = entity_version + 1
                WHERE public_id = ? AND kind = 'SIZE_EXCHANGE' AND status = 'RECEIVED'
                """, status, at, actor.publicId(), rejected ? at : null, rejected ? actor.publicId() : null,
                rejected ? "REJECTED_DAMAGED" : null, returnId);
        if (changedItem != 1 || changedReturn != 1) throw new IllegalStateException("Exchange inspection changed concurrently.");
        support.recordCommand(actor, orderId, returnId, key, "INSPECT", fingerprint, at);
        audit.append(actor, rejected ? "EXCHANGE_REJECTED_DAMAGED" : "EXCHANGE_INSPECTED", "RETURN_REQUEST", returnId,
                fulfillment.branch().id(), fulfillment.location().id(), Map.of("orderId", orderId, "restocked", line.restock()));
        intents.record(orderId, rejected ? "RETURN_REJECTED" : "RETURN_INSPECTED", returnId);
        return new ReturnState(returnId, status);
    }

    ReturnState issue(SessionPrincipal actor, UUID orderId, UUID returnId, String idempotencyKey) {
        String key = ReturnCommandSupport.key(idempotencyKey);
        String fingerprint = ReturnCommandSupport.digest("ISSUE_EXCHANGE|" + orderId + "|" + returnId);
        var context = lockExchange(actor, orderId, returnId);
        if (support.replay(actor, key, "ISSUE_EXCHANGE", fingerprint) != null) return new ReturnState(returnId, "CLOSED");
        if (!"INSPECTED".equals(context.status())) throw exchangeNotIssuable();
        var item = exchangeItem(returnId);
        if (!Long.valueOf(0).equals(item.damagedCustomer()) || item.holdId() == null) throw exchangeNotIssuable();

        Instant now = clock.instant();
        var fulfillment = context.fulfillment();
        exchangeInventory.issue(item.holdId(), context.facts().ownerAccountId(), item.targetId(), fulfillment.location(),
                item.quantity(), returnId, item.id(), orderId, actor.publicId(), now);
        LocalDateTime at = LocalDateTime.ofInstant(now, ZoneOffset.UTC);
        int changed = jdbc.update("""
                UPDATE fulfillment_return_request SET status = 'CLOSED', closure_reason = 'EXCHANGE_ISSUED',
                    issued_at = ?, issued_by = ?, closed_at = ?, closed_by = ?, entity_version = entity_version + 1
                WHERE public_id = ? AND kind = 'SIZE_EXCHANGE' AND status = 'INSPECTED'
                """, at, actor.publicId(), at, actor.publicId(), returnId);
        if (changed != 1) throw exchangeNotIssuable();
        support.recordCommand(actor, orderId, returnId, key, "ISSUE_EXCHANGE", fingerprint, at);
        audit.append(actor, "EXCHANGE_ISSUED", "RETURN_REQUEST", returnId,
                fulfillment.branch().id(), fulfillment.location().id(), Map.of("orderId", orderId, "quantity", item.quantity()));
        intents.record(orderId, "EXCHANGE_ISSUED", returnId);
        return new ReturnState(returnId, "CLOSED");
    }

    void reserveReplacement(UUID returnId, CustomerOrder.PaymentFacts facts, PickupFulfillment fulfillment, Instant now) {
        ExchangeItem item = exchangeItem(returnId);
        var original = facts.items().stream().filter(line -> line.orderItemId().equals(item.orderItemId())).findFirst().orElseThrow();
        var target = variants.findLockedByPublicId(item.targetId()).orElseThrow(ReturnCommandSupport::replacementIneligible);
        support.validateReplacement(original, target);
        UUID holdId = exchangeInventory.reserve(facts.ownerAccountId(), target, fulfillment.location(), item.quantity(), now);
        if (jdbc.update("""
                UPDATE fulfillment_return_item SET exchange_reservation_public_id = ?
                WHERE public_id = ? AND exchange_reservation_public_id IS NULL
                """, holdId, item.id()) != 1) throw new IllegalStateException("Exchange already has a stock hold.");
    }

    void releaseReplacement(UUID returnId, CustomerOrder.PaymentFacts facts, PickupFulfillment fulfillment, Instant now) {
        ExchangeItem item = exchangeItem(returnId);
        if (item.holdId() == null) throw new IllegalStateException("Approved exchange is missing a hold.");
        exchangeInventory.release(item.holdId(), facts.ownerAccountId(), item.targetId(), fulfillment.location(),
                item.quantity(), now, false);
    }

    private ExchangeContext lockExchange(SessionPrincipal actor, UUID orderId, UUID returnId) {
        var order = support.lockActorAndOrder(actor, orderId);
        var facts = order.paymentFacts();
        support.requireStaff(actor, facts.locationId());
        var fulfillment = support.lockFulfillment(order, facts.locationId());
        var current = support.lockReturn(orderId, returnId, fulfillment.publicId());
        if (current.kind() != Kind.SIZE_EXCHANGE) throw ReturnCommandSupport.returnNotFound();
        return new ExchangeContext(facts, fulfillment, current.status());
    }

    private static BusinessConflictException exchangeNotIssuable() {
        return ReturnCommandSupport.conflict("EXCHANGE_NOT_ISSUABLE", "This exchange is not ready to issue.");
    }

    private ExchangeItem exchangeItem(UUID returnId) {
        return jdbc.queryForObject("""
                SELECT i.public_id, i.order_item_public_id, i.target_variant_public_id, i.quantity,
                    i.exchange_reservation_public_id, i.damaged_customer_quantity
                FROM fulfillment_return_item i JOIN fulfillment_return_request r ON r.id = i.return_request_id WHERE r.public_id = ?
                """, (rs, row) -> new ExchangeItem(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
                        rs.getObject(3, UUID.class), rs.getLong(4), rs.getObject(5, UUID.class), rs.getObject(6, Long.class)), returnId);
    }
}
