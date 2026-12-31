package com.shoecommerce.fulfillment;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import com.shoecommerce.audit.AuditWriter;
import com.shoecommerce.catalog.ProductVariantRepository;
import com.shoecommerce.fulfillment.ReturnCommandSupport.Access;
import com.shoecommerce.fulfillment.ReturnCommandSupport.Action;
import com.shoecommerce.fulfillment.ReturnCommandSupport.CurrentReturn;
import com.shoecommerce.identity.AuthorizationPolicy;
import com.shoecommerce.identity.PermissionCode;
import com.shoecommerce.identity.SessionPrincipal;
import com.shoecommerce.inventory.InventoryBalance;
import com.shoecommerce.inventory.InventoryBalanceRepository;
import com.shoecommerce.inventory.StockMovement;
import com.shoecommerce.inventory.StockMovementRepository;
import com.shoecommerce.notification.NotificationIntents;
import com.shoecommerce.order.CustomerOrder;
import com.shoecommerce.order.CustomerOrderRepository;
import com.shoecommerce.order.OrderPaidComponents;
import com.shoecommerce.payment.VoidService;
import com.shoecommerce.platform.api.InvalidRequestException;
import com.shoecommerce.platform.api.ResourceNotFoundException;

@Service
public class ReturnRequestService {
    public enum Kind { REFUND_RETURN, SIZE_EXCHANGE }
    public record Line(UUID orderItemId, long quantity, UUID targetVariantId) { }
    public record Create(Kind kind, String reason, List<Line> items) { }
    public record Created(UUID returnId) { }
    public record ReturnState(UUID returnId, String status) { }
    public record InspectionLine(UUID returnItemId, long restock, long damagedCustomer, long damagedMerchant) { }
    public record InspectionResult(UUID returnId, String status, BigDecimal approvedAmount) { }
    public record ReturnPage(List<ReturnView> returns, List<EligibleItem> items, Instant requestUntil, boolean hasMore) { }
    public record WorkPage(List<WorkItem> items, boolean hasMore) { }
    public record WorkItem(UUID orderId, UUID returnId, Kind kind, String status, String refundStatus,
            String locationName, Instant createdAt) { }
    public record RefundWork(UUID returnId, String status, String refundStatus, String approvedRefundAmount) { }
    public record ReturnView(UUID returnId, Kind kind, String status, String reason, String closureReason,
            Instant createdAt, Instant exchangeHeldUntil, String refundStatus, String approvedRefundAmount, List<ReturnLine> items) { }
    public record ReturnLine(UUID returnItemId, UUID orderItemId, long quantity, String sku, String size, String color,
            UUID targetVariantId, String targetSize, String targetColor, Long restock, Long damagedCustomer, Long damagedMerchant) { }
    public record EligibleItem(UUID orderItemId, long remainingQuantity, String sku, String size, String color,
            List<Replacement> replacements) { }
    public record Replacement(UUID variantId, String size, String color) { }

    private record ReturnItem(UUID id, UUID orderItemId, UUID variantId, long quantity, long orderedQuantity) { }
    private record InspectedItem(ReturnItem item, InspectionLine inspection, long approvedQuantity, BigDecimal amount) { }

    private final JdbcTemplate jdbc;
    private final CustomerOrderRepository orders;
    private final PickupFulfillmentRepository fulfillments;
    private final ProductVariantRepository variants;
    private final OrderPaidComponents paidComponents;
    private final InventoryBalanceRepository balances;
    private final StockMovementRepository movements;
    private final AuthorizationPolicy authorization;
    private final AuditWriter audit;
    private final NotificationIntents intents;
    private final Clock clock;
    private final VoidService reversals;
    private final TransactionTemplate transactions;
    private final ExchangeHoldExpiryService exchangeExpiry;
    private final ReturnCommandSupport support;
    private final ReturnQueryService queries;
    private final ReturnExchangeService exchanges;

    ReturnRequestService(JdbcTemplate jdbc, CustomerOrderRepository orders, PickupFulfillmentRepository fulfillments,
            ProductVariantRepository variants, OrderPaidComponents paidComponents, InventoryBalanceRepository balances,
            StockMovementRepository movements, AuthorizationPolicy authorization, AuditWriter audit, Clock clock,
            VoidService reversals, PlatformTransactionManager transactionManager, ExchangeHoldExpiryService exchangeExpiry,
            NotificationIntents intents, ReturnCommandSupport support, ReturnQueryService queries,
            ReturnExchangeService exchanges) {
        this.jdbc = jdbc;
        this.orders = orders;
        this.fulfillments = fulfillments;
        this.variants = variants;
        this.paidComponents = paidComponents;
        this.balances = balances;
        this.movements = movements;
        this.authorization = authorization;
        this.audit = audit;
        this.intents = intents;
        this.clock = clock;
        this.reversals = reversals;
        this.transactions = new TransactionTemplate(transactionManager);
        this.exchangeExpiry = exchangeExpiry;
        this.support = support;
        this.queries = queries;
        this.exchanges = exchanges;
    }

    @Transactional(readOnly = true)
    public ReturnPage listOwn(SessionPrincipal actor, UUID orderId, int page, int size) {
        return listOwn(actor, orderId, page, size, null);
    }

    @Transactional(readOnly = true)
    public ReturnPage listOwn(SessionPrincipal actor, UUID orderId, int page, int size, UUID focus) {
        return queries.list(actor, orderId, page, size, Access.CUSTOMER, focus);
    }

    @Transactional(readOnly = true)
    public ReturnPage listForLocation(SessionPrincipal actor, UUID orderId, int page, int size, UUID focus) {
        return queries.list(actor, orderId, page, size, Access.STAFF, focus);
    }

    @Transactional(readOnly = true)
    public WorkPage queue(SessionPrincipal actor, int page, int size) {
        return queries.queue(actor, page, size);
    }

    @Transactional(readOnly = true)
    public List<RefundWork> refundsForExecution(SessionPrincipal actor, UUID orderId) {
        return queries.refundsForExecution(actor, orderId);
    }

    @Transactional
    public Created create(SessionPrincipal actor, UUID orderId, String idempotencyKey, Create request) {
        return create(actor, orderId, idempotencyKey, request, Access.EITHER);
    }

    @Transactional
    public Created createOwn(SessionPrincipal actor, UUID orderId, String idempotencyKey, Create request) {
        return create(actor, orderId, idempotencyKey, request, Access.CUSTOMER);
    }

    @Transactional
    public Created createForLocation(SessionPrincipal actor, UUID orderId, String idempotencyKey, Create request) {
        return create(actor, orderId, idempotencyKey, request, Access.STAFF);
    }

    private Created create(SessionPrincipal actor, UUID orderId, String idempotencyKey, Create request, Access access) {
        String key = ReturnCommandSupport.key(idempotencyKey);
        Create command = ReturnCommandSupport.validate(request);
        String fingerprint = ReturnCommandSupport.fingerprint(orderId, command);
        CustomerOrder order = support.lockActorAndOrder(actor, orderId);
        var facts = order.paymentFacts();
        support.authorize(actor, facts, access);

        var prior = support.replay(actor, key, "CREATE", fingerprint);
        if (prior != null) return new Created(prior.returnId());

        PickupFulfillment fulfillment = fulfillments.findLockedByOrder(order)
                .orElseThrow(ReturnCommandSupport::notEligible);
        if (!fulfillment.location().publicId().equals(facts.locationId()) || !facts.paid() || !support.hasVnpayCapture(orderId)) {
            throw ReturnCommandSupport.notEligible();
        }
        Instant completion = ReturnCommandSupport.completedAt(fulfillment);
        if (completion == null) throw ReturnCommandSupport.notEligible();
        Instant now = clock.instant();
        if (now.isAfter(completion.plus(ReturnCommandSupport.REQUEST_WINDOW))) {
            throw ReturnCommandSupport.conflict("RETURN_WINDOW_EXPIRED", "This order's return window has ended.");
        }

        var orderItems = facts.items().stream().collect(Collectors.toMap(CustomerOrder.ItemFacts::orderItemId, Function.identity()));
        var consumed = support.consumedQuantities(orderId);
        for (Line line : command.items()) {
            var item = orderItems.get(line.orderItemId());
            if (item == null) throw new InvalidRequestException("INVALID_RETURN_ITEM", "Return item does not belong to the order.");
            long remaining = item.quantity() - consumed.getOrDefault(item.orderItemId(), 0L);
            if (line.quantity() > remaining) {
                throw ReturnCommandSupport.conflict("RETURN_QUANTITY_EXCEEDED", "The requested quantity exceeds the remaining eligible quantity.");
            }
            if (command.kind() == Kind.SIZE_EXCHANGE) support.validateReplacement(item, line.targetVariantId());
        }

        UUID returnId = UUID.randomUUID();
        LocalDateTime createdAt = LocalDateTime.ofInstant(now, ZoneOffset.UTC);
        int inserted = jdbc.update("""
                INSERT INTO fulfillment_return_request
                    (public_id, order_id, fulfillment_id, location_id, actor_account_public_id, kind, status, reason, created_at)
                SELECT ?, o.id, f.id, f.location_id, ?, ?, 'REQUESTED', ?, ?
                FROM commerce_order o JOIN pickup_fulfillment f ON f.order_id = o.id
                WHERE o.public_id = ? AND f.public_id = ?
                """, returnId, actor.publicId(), command.kind().name(), command.reason(), createdAt, orderId, fulfillment.publicId());
        if (inserted != 1) throw new IllegalStateException("Locked return order and fulfillment were not found.");
        for (Line line : command.items()) {
            jdbc.update("""
                    INSERT INTO fulfillment_return_item
                        (public_id, return_request_id, order_item_public_id, quantity, target_variant_public_id)
                    SELECT ?, id, ?, ?, ? FROM fulfillment_return_request WHERE public_id = ?
                    """, UUID.randomUUID(), line.orderItemId(), line.quantity(), line.targetVariantId(), returnId);
        }
        support.recordCommand(actor, orderId, returnId, key, "CREATE", fingerprint, createdAt);
        audit.append(actor, "RETURN_REQUESTED", "RETURN_REQUEST", returnId, fulfillment.branch().id(), fulfillment.location().id(),
                Map.of("orderId", orderId, "kind", command.kind().name(), "itemCount", command.items().size()));
        intents.record(orderId, "RETURN_REQUESTED", returnId);
        return new Created(returnId);
    }

    @Transactional
    public ReturnState approveRefundReturn(SessionPrincipal actor, UUID orderId, UUID returnId, String idempotencyKey) {
        return changeState(actor, orderId, returnId, idempotencyKey, Action.APPROVE, "");
    }

    @Transactional
    public ReturnState reject(SessionPrincipal actor, UUID orderId, UUID returnId, String idempotencyKey, String reason) {
        if (reason == null || reason.isBlank() || reason.strip().length() > 500) {
            throw new InvalidRequestException("INVALID_RETURN_REQUEST", "A rejection reason of up to 500 characters is required.");
        }
        return changeState(actor, orderId, returnId, idempotencyKey, Action.REJECT, reason.strip());
    }

    @Transactional
    public ReturnState cancel(SessionPrincipal actor, UUID orderId, UUID returnId, String idempotencyKey) {
        return changeState(actor, orderId, returnId, idempotencyKey, Action.CANCEL, "");
    }

    @Transactional
    public ReturnState cancelOwn(SessionPrincipal actor, UUID orderId, UUID returnId, String idempotencyKey) {
        return changeState(actor, orderId, returnId, idempotencyKey, Action.CANCEL, "", Access.CUSTOMER);
    }

    @Transactional
    public ReturnState cancelForLocation(SessionPrincipal actor, UUID orderId, UUID returnId, String idempotencyKey) {
        return changeState(actor, orderId, returnId, idempotencyKey, Action.CANCEL, "", Access.STAFF);
    }

    @Transactional
    public ReturnState receiveRefundReturn(SessionPrincipal actor, UUID orderId, UUID returnId, String idempotencyKey) {
        return changeState(actor, orderId, returnId, idempotencyKey, Action.RECEIVE, "");
    }

    @Transactional
    public InspectionResult inspectRefundReturn(SessionPrincipal actor, UUID orderId, UUID returnId, String idempotencyKey,
            List<InspectionLine> submitted) {
        String key = ReturnCommandSupport.key(idempotencyKey);
        List<InspectionLine> lines = ReturnCommandSupport.validateInspection(submitted);
        String fingerprint = ReturnCommandSupport.digest("INSPECT|" + orderId + "|" + returnId + "|" + lines);
        CustomerOrder order = support.lockActorAndOrder(actor, orderId);
        UUID locationId = order.paymentFacts().locationId();
        support.requireStaff(actor, locationId);
        PickupFulfillment fulfillment = support.lockFulfillment(order, locationId);
        CurrentReturn current = support.lockReturn(orderId, returnId, fulfillment.publicId());
        if (support.replay(actor, key, "INSPECT", fingerprint) != null) {
            BigDecimal amount = jdbc.queryForObject("""
                    SELECT SUM(i.approved_refund_amount) FROM fulfillment_return_item i
                    JOIN fulfillment_return_request r ON r.id = i.return_request_id WHERE r.public_id = ?
                    """, BigDecimal.class, returnId);
            if (amount == null) throw new IllegalStateException("Inspected return shares are missing.");
            return new InspectionResult(returnId, amount.signum() == 0 ? "CLOSED" : "INSPECTED", amount);
        }
        if (current.kind() != Kind.REFUND_RETURN || !"RECEIVED".equals(current.status())) {
            throw ReturnCommandSupport.conflict("RETURN_STATE_CONFLICT", "Only a received refund return can be inspected here.");
        }

        Map<UUID, ReturnItem> items = jdbc.query("""
                SELECT i.public_id, i.order_item_public_id, oi.variant_public_id, i.quantity, oi.quantity
                FROM fulfillment_return_item i JOIN fulfillment_return_request r ON r.id = i.return_request_id
                JOIN commerce_order_item oi ON oi.public_id = i.order_item_public_id AND oi.order_id = r.order_id
                WHERE r.public_id = ?
                """, (rs, row) -> new ReturnItem(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
                rs.getObject(3, UUID.class), rs.getLong(4), rs.getLong(5)), returnId).stream()
                .collect(Collectors.toMap(ReturnItem::id, Function.identity()));
        if (items.size() != lines.size() || lines.stream().anyMatch(line -> !items.containsKey(line.returnItemId()))) {
            throw ReturnCommandSupport.invalidInspection("Inspect every item in this return exactly once.");
        }
        Map<UUID, BigDecimal> paidByItem = paidComponents.read(orderId).stream()
                .filter(component -> component.key().type() == OrderPaidComponents.PaidComponentType.ORDER_ITEM)
                .collect(Collectors.toMap(component -> component.key().publicId(), OrderPaidComponents.PaidComponent::amount));
        Map<UUID, Long> previouslyApproved = jdbc.query("""
                SELECT i.order_item_public_id, SUM(i.approved_refund_quantity) FROM fulfillment_return_item i
                JOIN fulfillment_return_request r ON r.id = i.return_request_id
                JOIN commerce_order o ON o.id = r.order_id
                WHERE o.public_id = ? AND r.public_id <> ? AND r.kind = 'REFUND_RETURN'
                    AND r.status IN ('INSPECTED','CLOSED') AND i.approved_refund_quantity IS NOT NULL
                GROUP BY i.order_item_public_id
                """, (rs, row) -> Map.entry(rs.getObject(1, UUID.class), rs.getLong(2)), orderId, returnId)
                .stream().collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));

        List<InspectedItem> inspected = new ArrayList<>(lines.size());
        BigDecimal total = BigDecimal.ZERO;
        for (InspectionLine line : lines) {
            ReturnItem item = items.get(line.returnItemId());
            if (line.restock() > item.quantity() || line.damagedCustomer() > item.quantity() - line.restock()
                    || line.damagedMerchant() != item.quantity() - line.restock() - line.damagedCustomer()) {
                throw ReturnCommandSupport.invalidInspection("Disposition quantities must sum to the returned quantity for each item.");
            }
            long approved = item.quantity() - line.damagedCustomer();
            long assigned = previouslyApproved.getOrDefault(item.orderItemId(), 0L);
            if (assigned > item.orderedQuantity() - approved) {
                throw ReturnCommandSupport.conflict("RETURN_QUANTITY_EXCEEDED", "The approved quantity exceeds the remaining order quantity.");
            }
            BigDecimal share = ReturnRefundShare.assign(paidByItem.getOrDefault(item.orderItemId(), BigDecimal.ZERO),
                    item.orderedQuantity(), assigned, approved);
            inspected.add(new InspectedItem(item, line, approved, share));
            total = total.add(share);
        }

        Instant now = clock.instant();
        LocalDateTime at = LocalDateTime.ofInstant(now, ZoneOffset.UTC);
        for (InspectedItem result : inspected) {
            var line = result.inspection();
            int updated = jdbc.update("""
                    UPDATE fulfillment_return_item SET restock_quantity = ?, damaged_customer_quantity = ?,
                        damaged_merchant_quantity = ?, approved_refund_quantity = ?, approved_refund_amount = ?
                    WHERE public_id = ? AND approved_refund_quantity IS NULL
                    """, line.restock(), line.damagedCustomer(), line.damagedMerchant(), result.approvedQuantity(),
                    result.amount(), result.item().id());
            if (updated != 1) throw ReturnCommandSupport.conflict("RETURN_STATE_CONFLICT", "This return item has already been inspected.");
        }

        restock(actor, orderId, returnId, fulfillment, inspected, now);
        boolean closed = total.signum() == 0;
        String status = closed ? "CLOSED" : "INSPECTED";
        String closureReason = !closed ? null : inspected.stream().anyMatch(item -> item.approvedQuantity() > 0)
                ? "CLOSED_ZERO_REFUND" : "REJECTED_DAMAGED";
        int updated = jdbc.update("""
                UPDATE fulfillment_return_request SET status = ?, inspected_at = ?, inspected_by = ?,
                    closed_at = ?, closed_by = ?, closure_reason = ?, entity_version = entity_version + 1
                WHERE public_id = ? AND status = 'RECEIVED'
                """, status, at, actor.publicId(), closed ? at : null, closed ? actor.publicId() : null, closureReason, returnId);
        if (updated != 1) throw ReturnCommandSupport.conflict("RETURN_STATE_CONFLICT", "This return has already changed.");
        support.recordCommand(actor, orderId, returnId, key, "INSPECT", fingerprint, at);
        audit.append(actor, "RETURN_INSPECTED", "RETURN_REQUEST", returnId,
                fulfillment.branch().id(), fulfillment.location().id(),
                Map.of("orderId", orderId, "status", status, "approvedRefundAmount", total, "items", lines));
        intents.record(orderId, "RETURN_INSPECTED", returnId);
        return new InspectionResult(returnId, status, total);
    }

    @Transactional(propagation = Propagation.NEVER)
    public VoidService.Reservation reserveRefund(SessionPrincipal actor, UUID orderId, UUID returnId, String idempotencyKey) {
        return reserveRefund(actor, orderId, returnId, idempotencyKey, false);
    }

    @Transactional(propagation = Propagation.NEVER)
    public VoidService.Reservation reserveRefundRetry(SessionPrincipal actor, UUID orderId, UUID returnId, String idempotencyKey) {
        return reserveRefund(actor, orderId, returnId, idempotencyKey, true);
    }

    @Transactional(propagation = Propagation.NEVER)
    public VoidService.VoidView executeRefund(SessionPrincipal actor, UUID orderId, UUID returnId, String idempotencyKey, boolean retry) {
        return reversals.execute(reserveRefund(actor, orderId, returnId, idempotencyKey, retry));
    }

    @Transactional(propagation = Propagation.NEVER)
    public ReturnState approveSizeExchange(SessionPrincipal actor, UUID orderId, UUID returnId, String idempotencyKey) {
        String key = exchanges.expireForTransition(actor, orderId, returnId, idempotencyKey);
        return transactions.execute(status -> changeState(actor, orderId, returnId, key, Action.APPROVE_EXCHANGE, null));
    }

    @Transactional(propagation = Propagation.NEVER)
    public ReturnState receiveSizeExchange(SessionPrincipal actor, UUID orderId, UUID returnId, String idempotencyKey) {
        String key = exchanges.expireForTransition(actor, orderId, returnId, idempotencyKey);
        ReturnState result = transactions.execute(status -> changeState(actor, orderId, returnId, key, Action.RECEIVE_EXCHANGE, null));
        if ("EXPIRED".equals(result.status())) throw ReturnCommandSupport.conflict("RETURN_EXPIRED", "The exchange hold has expired.");
        return result;
    }

    @Transactional
    public ReturnState inspectSizeExchange(SessionPrincipal actor, UUID orderId, UUID returnId, String idempotencyKey,
            InspectionLine line) {
        return exchanges.inspect(actor, orderId, returnId, idempotencyKey, line);
    }

    @Transactional
    public ReturnState issueSizeExchange(SessionPrincipal actor, UUID orderId, UUID returnId, String idempotencyKey) {
        return exchanges.issue(actor, orderId, returnId, idempotencyKey);
    }

    private VoidService.Reservation reserveRefund(SessionPrincipal actor, UUID orderId, UUID returnId,
            String idempotencyKey, boolean retry) {
        String key = ReturnCommandSupport.key(idempotencyKey);
        reversals.requireMatchingRefundScope(actor, orderId, returnId, key, retry);
        return transactions.execute(status -> reserveLockedRefund(actor, orderId, returnId, key, retry));
    }

    private VoidService.Reservation reserveLockedRefund(SessionPrincipal actor, UUID orderId, UUID returnId,
            String key, boolean retry) {
        CustomerOrder order = support.lockActorAndOrder(actor, orderId);
        var facts = order.paymentFacts();
        authorization.requirePermission(actor, PermissionCode.ORDER_CANCEL);
        authorization.requireLocationAccess(actor, facts.locationId());
        var fulfillment = support.lockFulfillment(order, facts.locationId());
        var current = support.lockReturn(orderId, returnId, fulfillment.publicId());
        if (current.kind() != Kind.REFUND_RETURN) {
            throw ReturnCommandSupport.conflict("RETURN_STATE_CONFLICT", "Only a refund return can reserve a refund.");
        }
        return reversals.reserveRefund(actor, facts, returnId, key, "INSPECTED".equals(current.status()), retry);
    }

    private void restock(SessionPrincipal actor, UUID orderId, UUID returnId, PickupFulfillment fulfillment,
            List<InspectedItem> inspected, Instant now) {
        var stockItems = inspected.stream().filter(item -> item.inspection().restock() > 0).toList();
        if (stockItems.isEmpty()) return;
        var variantIds = stockItems.stream().map(item -> item.item().variantId()).distinct().toList();
        var orderedVariants = variants.findAllByPublicId(variantIds);
        if (orderedVariants.size() != variantIds.size()) throw ReturnCommandSupport.missingBalance();
        Map<UUID, InventoryBalance> locked = new HashMap<>();
        for (var variant : orderedVariants) {
            locked.put(variant.publicId(), balances.findLockedByVariantAndLocation(variant, fulfillment.location())
                    .orElseThrow(ReturnCommandSupport::missingBalance));
        }
        for (InspectedItem item : stockItems) {
            var balance = locked.get(item.item().variantId());
            long quantity = item.inspection().restock();
            balance.receive(quantity, now);
            movements.save(StockMovement.returnRestock(returnId, item.item().id(), orderId, actor.publicId(), balance, quantity, now));
        }
    }

    private ReturnState changeState(SessionPrincipal actor, UUID orderId, UUID returnId, String idempotencyKey,
            Action action, String reason) {
        return changeState(actor, orderId, returnId, idempotencyKey, action, reason, Access.EITHER);
    }

    private ReturnState changeState(SessionPrincipal actor, UUID orderId, UUID returnId, String idempotencyKey,
            Action action, String reason, Access access) {
        String key = ReturnCommandSupport.key(idempotencyKey);
        String fingerprint = ReturnCommandSupport.digest(action.name() + "|" + orderId + "|" + returnId + "|" + reason);
        CustomerOrder order = support.lockActorAndOrder(actor, orderId);
        var facts = order.paymentFacts();
        boolean ownerCancel = action == Action.CANCEL && access != Access.STAFF && Objects.equals(facts.ownerAccountId(), actor.publicId());
        support.authorize(actor, facts, access == Access.CUSTOMER || ownerCancel ? Access.CUSTOMER : Access.STAFF);
        PickupFulfillment fulfillment = support.lockFulfillment(order, facts.locationId());
        CurrentReturn current = support.lockReturn(orderId, returnId, fulfillment.publicId());
        String command = switch (action) {
            case APPROVE_EXCHANGE -> Action.APPROVE.name();
            case RECEIVE_EXCHANGE -> Action.RECEIVE.name();
            default -> action.name();
        };
        if (support.replay(actor, key, command, fingerprint) != null) return new ReturnState(returnId, action.status);
        if (action == Action.RECEIVE_EXCHANGE && "EXPIRED".equals(current.status())) {
            return new ReturnState(returnId, current.status());
        }

        boolean allowed = switch (action) {
            case APPROVE -> current.kind() == Kind.REFUND_RETURN && "REQUESTED".equals(current.status());
            case APPROVE_EXCHANGE -> current.kind() == Kind.SIZE_EXCHANGE && "REQUESTED".equals(current.status());
            case REJECT -> "REQUESTED".equals(current.status());
            case CANCEL -> "REQUESTED".equals(current.status())
                    || (!ownerCancel && "APPROVED".equals(current.status()));
            case RECEIVE -> current.kind() == Kind.REFUND_RETURN && "APPROVED".equals(current.status());
            case RECEIVE_EXCHANGE -> current.kind() == Kind.SIZE_EXCHANGE && "APPROVED".equals(current.status());
        };
        if (!allowed) throw ReturnCommandSupport.conflict("RETURN_STATE_CONFLICT", "This return cannot perform the requested action in its current state.");

        Instant instant = clock.instant();
        if (action == Action.APPROVE_EXCHANGE) exchanges.reserveReplacement(returnId, facts, fulfillment, instant);
        if (action == Action.RECEIVE_EXCHANGE && exchangeExpiry.expireLocked(facts, fulfillment, returnId)) {
            return new ReturnState(returnId, "EXPIRED");
        }
        boolean releaseExchange = action == Action.CANCEL && current.kind() == Kind.SIZE_EXCHANGE
                && "APPROVED".equals(current.status());
        if (releaseExchange) {
            exchanges.releaseReplacement(returnId, facts, fulfillment, instant);
        }
        LocalDateTime now = LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
        int updated = jdbc.update("""
                UPDATE fulfillment_return_request SET status = ?, %1$s_at = ?, %1$s_by = ?, entity_version = entity_version + 1
                WHERE public_id = ? AND status = ?
                """.formatted(action.auditColumn), action.status, now, actor.publicId(), returnId, current.status());
        if (updated != 1) throw ReturnCommandSupport.conflict("RETURN_STATE_CONFLICT", "This return has already changed.");
        support.recordCommand(actor, orderId, returnId, key, command, fingerprint, now);
        Map<String, Object> factsAfter = action == Action.REJECT
                ? Map.of("orderId", orderId, "status", action.status, "reason", reason)
                : Map.of("orderId", orderId, "status", action.status);
        String auditAction = switch (action) {
            case APPROVE_EXCHANGE -> "EXCHANGE_APPROVED_STOCK_HELD";
            case CANCEL -> releaseExchange ? "EXCHANGE_HOLD_RELEASED" : "RETURN_" + action.status;
            default -> "RETURN_" + action.status;
        };
        audit.append(actor, auditAction, "RETURN_REQUEST", returnId,
                fulfillment.branch().id(), fulfillment.location().id(), factsAfter);
        intents.record(orderId, "RETURN_" + action.status, returnId);
        return new ReturnState(returnId, action.status);
    }
}
