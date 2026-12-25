package com.shoecommerce.fulfillment;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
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
import com.shoecommerce.notification.NotificationIntents;
import com.shoecommerce.catalog.ProductVariant;
import com.shoecommerce.catalog.ProductVariantRepository;
import com.shoecommerce.identity.AuthorizationPolicy;
import com.shoecommerce.identity.PermissionCode;
import com.shoecommerce.identity.SessionPrincipal;
import com.shoecommerce.identity.UserAccountRepository;
import com.shoecommerce.inventory.ExchangeInventoryService;
import com.shoecommerce.inventory.InventoryBalance;
import com.shoecommerce.inventory.InventoryBalanceRepository;
import com.shoecommerce.inventory.StockMovement;
import com.shoecommerce.inventory.StockMovementRepository;
import com.shoecommerce.order.CustomerOrder;
import com.shoecommerce.order.CustomerOrderRepository;
import com.shoecommerce.order.OrderPaidComponents;
import com.shoecommerce.payment.VoidService;
import com.shoecommerce.platform.api.BusinessConflictException;
import com.shoecommerce.platform.api.InvalidRequestException;
import com.shoecommerce.platform.api.ResourceNotFoundException;
import com.shoecommerce.pricing.VariantPriceRepository;

@Service
public class ReturnRequestService {
    private static final Duration REQUEST_WINDOW = Duration.ofDays(7);
    private static final int MAX_ITEMS = 50;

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
    private enum Access { CUSTOMER, STAFF, EITHER }
    private record PreviousCommand(UUID returnId, String type, String fingerprint) { }
    private record CurrentReturn(Kind kind, String status) { }
    private record ExchangeItem(UUID id, UUID orderItemId, UUID targetId, long quantity, UUID holdId, Long damagedCustomer) { }
    private record ExchangeContext(CustomerOrder.PaymentFacts facts, PickupFulfillment fulfillment, String status) { }
    private record ReturnItem(UUID id, UUID orderItemId, UUID variantId, long quantity, long orderedQuantity) { }
    private record InspectedItem(ReturnItem item, InspectionLine inspection, long approvedQuantity, BigDecimal amount) { }
    private record ReturnHeader(UUID id, Kind kind, String status, String reason, String closureReason,
            Instant createdAt, String refundStatus, String approvedAmount) { }
    private enum Action {
        APPROVE("APPROVED", "approved"), APPROVE_EXCHANGE("APPROVED", "approved"), REJECT("REJECTED", "rejected"),
        CANCEL("CANCELLED", "cancelled"), RECEIVE("RECEIVED", "received"), RECEIVE_EXCHANGE("RECEIVED", "received");

        private final String status;
        private final String auditColumn;

        Action(String status, String auditColumn) {
            this.status = status;
            this.auditColumn = auditColumn;
        }
    }

    private final JdbcTemplate jdbc;
    private final UserAccountRepository accounts;
    private final CustomerOrderRepository orders;
    private final PickupFulfillmentRepository fulfillments;
    private final ProductVariantRepository variants;
    private final VariantPriceRepository prices;
    private final OrderPaidComponents paidComponents;
    private final InventoryBalanceRepository balances;
    private final StockMovementRepository movements;
    private final AuthorizationPolicy authorization;
    private final AuditWriter audit;
    private final NotificationIntents intents;
    private final Clock clock;
    private final VoidService reversals;
    private final TransactionTemplate transactions;
    private final ExchangeInventoryService exchangeInventory;
    private final ExchangeHoldExpiryService exchangeExpiry;

    ReturnRequestService(JdbcTemplate jdbc, UserAccountRepository accounts, CustomerOrderRepository orders,
            PickupFulfillmentRepository fulfillments, ProductVariantRepository variants, VariantPriceRepository prices,
            OrderPaidComponents paidComponents, InventoryBalanceRepository balances, StockMovementRepository movements,
            AuthorizationPolicy authorization, AuditWriter audit, Clock clock, VoidService reversals,
            PlatformTransactionManager transactionManager, ExchangeInventoryService exchangeInventory,
            ExchangeHoldExpiryService exchangeExpiry, NotificationIntents intents) {
        this.jdbc = jdbc;
        this.accounts = accounts;
        this.orders = orders;
        this.fulfillments = fulfillments;
        this.variants = variants;
        this.prices = prices;
        this.paidComponents = paidComponents;
        this.balances = balances;
        this.movements = movements;
        this.authorization = authorization;
        this.audit = audit;
        this.intents = intents;
        this.clock = clock;
        this.reversals = reversals;
        this.transactions = new TransactionTemplate(transactionManager);
        this.exchangeInventory = exchangeInventory;
        this.exchangeExpiry = exchangeExpiry;
    }

    @Transactional(readOnly = true)
    public ReturnPage listOwn(SessionPrincipal actor, UUID orderId, int page, int size) {
        return list(actor, orderId, page, size, Access.CUSTOMER, null);
    }

    @Transactional(readOnly = true)
    public ReturnPage listForLocation(SessionPrincipal actor, UUID orderId, int page, int size, UUID focus) {
        return list(actor, orderId, page, size, Access.STAFF, focus);
    }

    @Transactional(readOnly = true)
    public WorkPage queue(SessionPrincipal actor, int page, int size) {
        authorization.requirePermission(actor, PermissionCode.FULFILL_ORDER);
        validatePage(page, size);
        var rows = jdbc.query("""
                SELECT o.public_id, r.public_id, r.kind, r.status, op.status, l.name, r.created_at
                FROM fulfillment_return_request r
                JOIN commerce_order o ON o.id = r.order_id
                JOIN org_location l ON l.id = r.location_id AND l.enabled = 1
                JOIN org_branch b ON b.id = l.branch_id AND b.enabled = 1
                LEFT JOIN payment_void_operation op ON op.return_request_public_id = r.public_id AND op.operation_kind = 'REFUND'
                WHERE r.status IN ('REQUESTED', 'APPROVED', 'RECEIVED', 'INSPECTED')
                    AND EXISTS (SELECT 1 FROM iam_staff_assignment a WHERE a.account_id = ?
                        AND a.location_id = l.id AND a.branch_id = b.id AND a.active = 1)
                ORDER BY r.created_at, r.id OFFSET ? ROWS FETCH NEXT ? ROWS ONLY
                """, (row, index) -> new WorkItem(row.getObject(1, UUID.class), row.getObject(2, UUID.class),
                    Kind.valueOf(row.getString(3)), row.getString(4), row.getString(5), row.getString(6),
                    row.getObject(7, LocalDateTime.class).toInstant(ZoneOffset.UTC)), actor.accountId(), (long) page * size, size + 1);
        return new WorkPage(rows.stream().limit(size).toList(), rows.size() > size);
    }

    @Transactional(readOnly = true)
    public List<RefundWork> refundsForExecution(SessionPrincipal actor, UUID orderId) {
        authorization.requirePermission(actor, PermissionCode.ORDER_CANCEL);
        var order = orders.findByPublicId(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("ORDER_NOT_FOUND", "Order not found."));
        authorization.requireLocationAccess(actor, order.paymentFacts().locationId());
        return jdbc.query("""
                SELECT r.public_id, r.status, op.status, amounts.approved_amount
                FROM fulfillment_return_request r JOIN commerce_order o ON o.id = r.order_id
                LEFT JOIN payment_void_operation op ON op.return_request_public_id = r.public_id AND op.operation_kind = 'REFUND'
                CROSS APPLY (SELECT SUM(i.approved_refund_amount) AS approved_amount FROM fulfillment_return_item i
                    WHERE i.return_request_id = r.id) amounts
                WHERE o.public_id = ? AND r.kind = 'REFUND_RETURN' AND r.status IN ('INSPECTED', 'CLOSED')
                    AND amounts.approved_amount > 0
                ORDER BY CASE WHEN r.status = 'INSPECTED' THEN 0 ELSE 1 END, r.created_at DESC, r.id DESC
                """, (row, index) -> new RefundWork(row.getObject(1, UUID.class), row.getString(2), row.getString(3),
                    row.getBigDecimal(4).toPlainString()), orderId);
    }

    private ReturnPage list(SessionPrincipal actor, UUID orderId, int page, int size, Access access, UUID focus) {
        validatePage(page, size);
        var order = orders.findByPublicId(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("ORDER_NOT_FOUND", "Order not found."));
        var facts = order.paymentFacts();
        authorize(actor, facts, access);
        var fulfillment = fulfillments.findByOrder(order).orElse(null);
        Instant completion = fulfillment == null || !fulfillment.location().publicId().equals(facts.locationId())
                ? null : completedAt(fulfillment);
        Instant deadline = completion != null && facts.paid() && hasVnpayCapture(orderId) ? completion.plus(REQUEST_WINDOW) : null;
        var items = deadline != null && !clock.instant().isAfter(deadline) ? eligibleItems(facts) : List.<EligibleItem>of();
        var requests = readRequests(orderId, page, size, focus);
        return new ReturnPage(requests.stream().limit(size).toList(), items, deadline, requests.size() > size);
    }

    private static void validatePage(int page, int size) {
        if (page < 0 || size < 1 || size > 50) {
            throw new InvalidRequestException("INVALID_RETURN_PAGE", "Use a nonnegative page and a size between 1 and 50.");
        }
    }

    private List<EligibleItem> eligibleItems(CustomerOrder.PaymentFacts facts) {
        var consumed = consumedQuantities(facts.orderId());
        var replacements = jdbc.query("""
                SELECT i.public_id, replacement.public_id, replacement.size, replacement.color
                FROM commerce_order o JOIN commerce_order_item i ON i.order_id = o.id
                JOIN catalog_product_variant original ON original.public_id = i.variant_public_id
                JOIN catalog_product_variant replacement ON replacement.product_id = original.product_id AND replacement.id <> original.id
                JOIN pricing_variant_price price ON price.variant_id = replacement.id AND price.valid_to IS NULL
                WHERE o.public_id = ? AND replacement.lifecycle_status = 'PUBLISHED' AND price.amount = i.unit_price_amount
                ORDER BY i.id, replacement.size, replacement.color, replacement.id
                """, rows -> {
                    var grouped = new HashMap<UUID, List<Replacement>>();
                    while (rows.next()) {
                        grouped.computeIfAbsent(rows.getObject(1, UUID.class), id -> new ArrayList<>())
                                .add(new Replacement(rows.getObject(2, UUID.class), rows.getString(3), rows.getString(4)));
                    }
                    return grouped;
                }, facts.orderId());
        return facts.items().stream().map(item -> new EligibleItem(item.orderItemId(),
                item.quantity() - consumed.getOrDefault(item.orderItemId(), 0L), item.sku(), item.size(), item.color(),
                List.copyOf(replacements.getOrDefault(item.orderItemId(), List.of()))))
                .filter(item -> item.remainingQuantity() > 0).toList();
    }

    private List<ReturnView> readRequests(UUID orderId, int page, int size, UUID focus) {
        return jdbc.query("""
                WITH request_page AS (
                    SELECT r.id, r.public_id, r.kind, r.status, r.reason, r.closure_reason, r.created_at,
                        CASE WHEN r.public_id = ? THEN 0 ELSE 1 END AS focus_rank
                    FROM fulfillment_return_request r JOIN commerce_order o ON o.id = r.order_id
                    WHERE o.public_id = ? ORDER BY focus_rank, r.created_at DESC, r.id DESC OFFSET ? ROWS FETCH NEXT ? ROWS ONLY
                )
                SELECT r.public_id AS return_id, r.kind, r.status, r.reason, r.closure_reason, r.created_at,
                    op.status AS refund_status, amounts.approved_amount,
                    i.public_id AS return_item_id, i.order_item_public_id, i.quantity, i.target_variant_public_id,
                    original.sku_snapshot, original.size_snapshot, original.color_snapshot,
                    target.size AS target_size, target.color AS target_color, i.restock_quantity,
                    i.damaged_customer_quantity, i.damaged_merchant_quantity,
                    CASE WHEN r.status = 'APPROVED' THEN h.expires_at END AS held_until
                FROM request_page r JOIN fulfillment_return_item i ON i.return_request_id = r.id
                JOIN commerce_order_item original ON original.public_id = i.order_item_public_id
                LEFT JOIN catalog_product_variant target ON target.public_id = i.target_variant_public_id
                LEFT JOIN inventory_reservation h ON h.public_id = i.exchange_reservation_public_id
                LEFT JOIN payment_void_operation op ON op.return_request_public_id = r.public_id AND op.operation_kind = 'REFUND'
                OUTER APPLY (SELECT SUM(approved_refund_amount) AS approved_amount FROM fulfillment_return_item a
                    WHERE a.return_request_id = r.id) amounts
                ORDER BY r.focus_rank, r.created_at DESC, r.id DESC, i.id
                """, rows -> {
                    var requests = new LinkedHashMap<ReturnHeader, List<ReturnLine>>();
                    var deadlines = new HashMap<UUID, Instant>();
                    while (rows.next()) {
                        var amount = rows.getBigDecimal("approved_amount");
                        var header = new ReturnHeader(rows.getObject("return_id", UUID.class), Kind.valueOf(rows.getString("kind")),
                                rows.getString("status"), rows.getString("reason"), rows.getString("closure_reason"),
                                rows.getObject("created_at", LocalDateTime.class).toInstant(ZoneOffset.UTC),
                                rows.getString("refund_status"), amount == null ? null : amount.toPlainString());
                        var deadline = rows.getObject("held_until", LocalDateTime.class);
                        if (deadline != null) deadlines.put(header.id(), deadline.toInstant(ZoneOffset.UTC));
                        requests.computeIfAbsent(header, request -> new ArrayList<>()).add(new ReturnLine(
                                rows.getObject("return_item_id", UUID.class), rows.getObject("order_item_public_id", UUID.class),
                                rows.getLong("quantity"), rows.getString("sku_snapshot"), rows.getString("size_snapshot"),
                                rows.getString("color_snapshot"), rows.getObject("target_variant_public_id", UUID.class),
                                rows.getString("target_size"), rows.getString("target_color"), rows.getObject("restock_quantity", Long.class),
                                rows.getObject("damaged_customer_quantity", Long.class), rows.getObject("damaged_merchant_quantity", Long.class)));
                    }
                    return requests.entrySet().stream().map(entry -> {
                        var header = entry.getKey();
                        return new ReturnView(header.id(), header.kind(), header.status(), header.reason(), header.closureReason(),
                                header.createdAt(), deadlines.get(header.id()), header.refundStatus(), header.approvedAmount(), List.copyOf(entry.getValue()));
                    }).toList();
                }, focus, orderId, (long) page * size, size + 1);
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
        String key = key(idempotencyKey);
        Create command = validate(request);
        String fingerprint = fingerprint(orderId, command);
        accounts.findByPublicIdForUpdate(actor.publicId()).orElseThrow();
        CustomerOrder order = orders.findLockedByPublicId(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("ORDER_NOT_FOUND", "Order not found."));
        var facts = order.paymentFacts();
        authorize(actor, facts, access);

        var prior = replay(actor, key, "CREATE", fingerprint);
        if (prior != null) return new Created(prior.returnId());

        PickupFulfillment fulfillment = fulfillments.findLockedByOrder(order)
                .orElseThrow(ReturnRequestService::notEligible);
        if (!fulfillment.location().publicId().equals(facts.locationId()) || !facts.paid() || !hasVnpayCapture(orderId)) {
            throw notEligible();
        }
        Instant completion = completedAt(fulfillment);
        if (completion == null) throw notEligible();
        Instant now = clock.instant();
        if (now.isAfter(completion.plus(REQUEST_WINDOW))) {
            throw conflict("RETURN_WINDOW_EXPIRED", "This order's return window has ended.");
        }

        var orderItems = facts.items().stream().collect(Collectors.toMap(CustomerOrder.ItemFacts::orderItemId, Function.identity()));
        var consumed = consumedQuantities(orderId);
        for (Line line : command.items()) {
            var item = orderItems.get(line.orderItemId());
            if (item == null) throw new InvalidRequestException("INVALID_RETURN_ITEM", "Return item does not belong to the order.");
            long remaining = item.quantity() - consumed.getOrDefault(item.orderItemId(), 0L);
            if (line.quantity() > remaining) {
                throw conflict("RETURN_QUANTITY_EXCEEDED", "The requested quantity exceeds the remaining eligible quantity.");
            }
            if (command.kind() == Kind.SIZE_EXCHANGE) validateReplacement(item, line.targetVariantId());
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
        recordCommand(actor, orderId, returnId, key, "CREATE", fingerprint, createdAt);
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
        String key = key(idempotencyKey);
        List<InspectionLine> lines = validateInspection(submitted);
        String fingerprint = digest("INSPECT|" + orderId + "|" + returnId + "|" + lines);
        CustomerOrder order = lockActorAndOrder(actor, orderId);
        UUID locationId = order.paymentFacts().locationId();
        requireStaff(actor, locationId);
        PickupFulfillment fulfillment = lockFulfillment(order, locationId);
        CurrentReturn current = lockReturn(orderId, returnId, fulfillment.publicId());
        if (replay(actor, key, "INSPECT", fingerprint) != null) {
            BigDecimal amount = jdbc.queryForObject("""
                    SELECT SUM(i.approved_refund_amount) FROM fulfillment_return_item i
                    JOIN fulfillment_return_request r ON r.id = i.return_request_id WHERE r.public_id = ?
                    """, BigDecimal.class, returnId);
            if (amount == null) throw new IllegalStateException("Inspected return shares are missing.");
            return new InspectionResult(returnId, amount.signum() == 0 ? "CLOSED" : "INSPECTED", amount);
        }
        if (current.kind() != Kind.REFUND_RETURN || !"RECEIVED".equals(current.status())) {
            throw conflict("RETURN_STATE_CONFLICT", "Only a received refund return can be inspected here.");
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
            throw invalidInspection("Inspect every item in this return exactly once.");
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
                throw invalidInspection("Disposition quantities must sum to the returned quantity for each item.");
            }
            long approved = item.quantity() - line.damagedCustomer();
            long assigned = previouslyApproved.getOrDefault(item.orderItemId(), 0L);
            if (assigned > item.orderedQuantity() - approved) {
                throw conflict("RETURN_QUANTITY_EXCEEDED", "The approved quantity exceeds the remaining order quantity.");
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
            if (updated != 1) throw conflict("RETURN_STATE_CONFLICT", "This return item has already been inspected.");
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
        if (updated != 1) throw conflict("RETURN_STATE_CONFLICT", "This return has already changed.");
        recordCommand(actor, orderId, returnId, key, "INSPECT", fingerprint, at);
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

    private VoidService.Reservation reserveRefund(SessionPrincipal actor, UUID orderId, UUID returnId,
            String idempotencyKey, boolean retry) {
        String key = key(idempotencyKey);
        reversals.requireMatchingRefundScope(actor, orderId, returnId, key, retry);
        return transactions.execute(status -> reserveLockedRefund(actor, orderId, returnId, key, retry));
    }

    private VoidService.Reservation reserveLockedRefund(SessionPrincipal actor, UUID orderId, UUID returnId,
            String key, boolean retry) {
        CustomerOrder order = lockActorAndOrder(actor, orderId);
        var facts = order.paymentFacts();
        authorization.requirePermission(actor, PermissionCode.ORDER_CANCEL);
        authorization.requireLocationAccess(actor, facts.locationId());
        var fulfillment = lockFulfillment(order, facts.locationId());
        var current = lockReturn(orderId, returnId, fulfillment.publicId());
        if (current.kind() != Kind.REFUND_RETURN) {
            throw conflict("RETURN_STATE_CONFLICT", "Only a refund return can reserve a refund.");
        }
        return reversals.reserveRefund(actor, facts, returnId, key, "INSPECTED".equals(current.status()), retry);
    }

    private void restock(SessionPrincipal actor, UUID orderId, UUID returnId, PickupFulfillment fulfillment,
            List<InspectedItem> inspected, Instant now) {
        var stockItems = inspected.stream().filter(item -> item.inspection().restock() > 0).toList();
        if (stockItems.isEmpty()) return;
        var variantIds = stockItems.stream().map(item -> item.item().variantId()).distinct().toList();
        var orderedVariants = variants.findAllByPublicId(variantIds);
        if (orderedVariants.size() != variantIds.size()) throw missingBalance();
        Map<UUID, InventoryBalance> locked = new HashMap<>();
        for (var variant : orderedVariants) {
            locked.put(variant.publicId(), balances.findLockedByVariantAndLocation(variant, fulfillment.location())
                    .orElseThrow(ReturnRequestService::missingBalance));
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
        String key = key(idempotencyKey);
        String fingerprint = digest(action.name() + "|" + orderId + "|" + returnId + "|" + reason);
        CustomerOrder order = lockActorAndOrder(actor, orderId);
        var facts = order.paymentFacts();
        boolean ownerCancel = action == Action.CANCEL && access != Access.STAFF && Objects.equals(facts.ownerAccountId(), actor.publicId());
        authorize(actor, facts, access == Access.CUSTOMER || ownerCancel ? Access.CUSTOMER : Access.STAFF);
        PickupFulfillment fulfillment = lockFulfillment(order, facts.locationId());
        CurrentReturn current = lockReturn(orderId, returnId, fulfillment.publicId());
        String command = switch (action) {
            case APPROVE_EXCHANGE -> Action.APPROVE.name();
            case RECEIVE_EXCHANGE -> Action.RECEIVE.name();
            default -> action.name();
        };
        if (replay(actor, key, command, fingerprint) != null) return new ReturnState(returnId, action.status);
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
        if (!allowed) throw conflict("RETURN_STATE_CONFLICT", "This return cannot perform the requested action in its current state.");

        Instant instant = clock.instant();
        if (action == Action.APPROVE_EXCHANGE) reserveReplacement(returnId, facts, fulfillment, instant);
        if (action == Action.RECEIVE_EXCHANGE && exchangeExpiry.expireLocked(facts, fulfillment, returnId)) {
            return new ReturnState(returnId, "EXPIRED");
        }
        boolean releaseExchange = action == Action.CANCEL && current.kind() == Kind.SIZE_EXCHANGE
                && "APPROVED".equals(current.status());
        if (releaseExchange) {
            releaseReplacement(returnId, facts, fulfillment, instant);
        }
        LocalDateTime now = LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
        int updated = jdbc.update("""
                UPDATE fulfillment_return_request SET status = ?, %1$s_at = ?, %1$s_by = ?, entity_version = entity_version + 1
                WHERE public_id = ? AND status = ?
                """.formatted(action.auditColumn), action.status, now, actor.publicId(), returnId, current.status());
        if (updated != 1) throw conflict("RETURN_STATE_CONFLICT", "This return has already changed.");
        recordCommand(actor, orderId, returnId, key, command, fingerprint, now);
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

    @Transactional(propagation = Propagation.NEVER)
    public ReturnState approveSizeExchange(SessionPrincipal actor, UUID orderId, UUID returnId, String idempotencyKey) {
        return changeExchangeState(actor, orderId, returnId, idempotencyKey, Action.APPROVE_EXCHANGE);
    }

    @Transactional(propagation = Propagation.NEVER)
    public ReturnState receiveSizeExchange(SessionPrincipal actor, UUID orderId, UUID returnId, String idempotencyKey) {
        ReturnState result = changeExchangeState(actor, orderId, returnId, idempotencyKey, Action.RECEIVE_EXCHANGE);
        if ("EXPIRED".equals(result.status())) throw conflict("RETURN_EXPIRED", "The exchange hold has expired.");
        return result;
    }

    @Transactional
    public ReturnState inspectSizeExchange(SessionPrincipal actor, UUID orderId, UUID returnId, String idempotencyKey,
            InspectionLine line) {
        String key = key(idempotencyKey);
        if (line == null) throw invalidInspection("Supply the exchange inspection quantities.");
        validateInspection(List.of(line));
        String fingerprint = digest("INSPECT_EXCHANGE|" + orderId + "|" + returnId + "|" + line);
        var context = lockExchange(actor, orderId, returnId);
        boolean rejected = line.damagedCustomer() > 0;
        String status = rejected ? "CLOSED" : "INSPECTED";
        if (replay(actor, key, "INSPECT", fingerprint) != null) return new ReturnState(returnId, status);
        if (!"RECEIVED".equals(context.status())) {
            throw conflict("RETURN_STATE_CONFLICT", "The exchange must be received before inspection.");
        }
        var item = exchangeItem(returnId);
        long quantity = item.quantity();
        if (!item.id().equals(line.returnItemId()) || line.restock() > quantity
                || line.damagedCustomer() > quantity - line.restock()
                || line.damagedMerchant() != quantity - line.restock() - line.damagedCustomer()
                || (rejected && line.damagedCustomer() != quantity)) {
            throw invalidInspection("Inspect the entire exchange item. Customer damage cannot be mixed with other dispositions.");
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
                        .orElseThrow(ReturnRequestService::missingBalance);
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
        recordCommand(actor, orderId, returnId, key, "INSPECT", fingerprint, at);
        audit.append(actor, rejected ? "EXCHANGE_REJECTED_DAMAGED" : "EXCHANGE_INSPECTED", "RETURN_REQUEST", returnId,
                fulfillment.branch().id(), fulfillment.location().id(), Map.of("orderId", orderId, "restocked", line.restock()));
        intents.record(orderId, rejected ? "RETURN_REJECTED" : "RETURN_INSPECTED", returnId);
        return new ReturnState(returnId, status);
    }

    @Transactional
    public ReturnState issueSizeExchange(SessionPrincipal actor, UUID orderId, UUID returnId, String idempotencyKey) {
        String key = key(idempotencyKey);
        String fingerprint = digest("ISSUE_EXCHANGE|" + orderId + "|" + returnId);
        var context = lockExchange(actor, orderId, returnId);
        if (replay(actor, key, "ISSUE_EXCHANGE", fingerprint) != null) return new ReturnState(returnId, "CLOSED");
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
        recordCommand(actor, orderId, returnId, key, "ISSUE_EXCHANGE", fingerprint, at);
        audit.append(actor, "EXCHANGE_ISSUED", "RETURN_REQUEST", returnId,
                fulfillment.branch().id(), fulfillment.location().id(), Map.of("orderId", orderId, "quantity", item.quantity()));
        intents.record(orderId, "EXCHANGE_ISSUED", returnId);
        return new ReturnState(returnId, "CLOSED");
    }

    private ExchangeContext lockExchange(SessionPrincipal actor, UUID orderId, UUID returnId) {
        var order = lockActorAndOrder(actor, orderId);
        var facts = order.paymentFacts();
        requireStaff(actor, facts.locationId());
        var fulfillment = lockFulfillment(order, facts.locationId());
        var current = lockReturn(orderId, returnId, fulfillment.publicId());
        if (current.kind() != Kind.SIZE_EXCHANGE) throw returnNotFound();
        return new ExchangeContext(facts, fulfillment, current.status());
    }

    private static BusinessConflictException exchangeNotIssuable() {
        return conflict("EXCHANGE_NOT_ISSUABLE", "This exchange is not ready to issue.");
    }

    private ReturnState changeExchangeState(SessionPrincipal actor, UUID orderId, UUID returnId, String idempotencyKey, Action action) {
        String key = key(idempotencyKey);
        authorization.requirePermission(actor, PermissionCode.FULFILL_ORDER);
        UUID locationId = jdbc.query("""
                SELECT l.public_id FROM fulfillment_return_request r JOIN commerce_order o ON o.id = r.order_id
                JOIN org_location l ON l.id = r.location_id WHERE o.public_id = ? AND r.public_id = ? AND r.kind = 'SIZE_EXCHANGE'
                """, (rs, row) -> rs.getObject(1, UUID.class), orderId, returnId).stream().findFirst()
                .orElseThrow(ReturnRequestService::returnNotFound);
        requireStaff(actor, locationId);
        exchangeExpiry.expireForLocation(locationId);
        return transactions.execute(status -> changeState(actor, orderId, returnId, key, action, null));
    }

    private void reserveReplacement(UUID returnId, CustomerOrder.PaymentFacts facts, PickupFulfillment fulfillment, Instant now) {
        ExchangeItem item = exchangeItem(returnId);
        var original = facts.items().stream().filter(line -> line.orderItemId().equals(item.orderItemId())).findFirst().orElseThrow();
        var target = variants.findLockedByPublicId(item.targetId()).orElseThrow(ReturnRequestService::replacementIneligible);
        validateReplacement(original, target);
        UUID holdId = exchangeInventory.reserve(facts.ownerAccountId(), target, fulfillment.location(), item.quantity(), now);
        if (jdbc.update("""
                UPDATE fulfillment_return_item SET exchange_reservation_public_id = ?
                WHERE public_id = ? AND exchange_reservation_public_id IS NULL
                """, holdId, item.id()) != 1) throw new IllegalStateException("Exchange already has a stock hold.");
    }

    private void releaseReplacement(UUID returnId, CustomerOrder.PaymentFacts facts, PickupFulfillment fulfillment,
            Instant now) {
        ExchangeItem item = exchangeItem(returnId);
        if (item.holdId() == null) throw new IllegalStateException("Approved exchange is missing a hold.");
        exchangeInventory.release(item.holdId(), facts.ownerAccountId(), item.targetId(), fulfillment.location(),
                item.quantity(), now, false);
    }

    private ExchangeItem exchangeItem(UUID returnId) {
        return jdbc.queryForObject("""
                SELECT i.public_id, i.order_item_public_id, i.target_variant_public_id, i.quantity,
                    i.exchange_reservation_public_id, i.damaged_customer_quantity
                FROM fulfillment_return_item i JOIN fulfillment_return_request r ON r.id = i.return_request_id WHERE r.public_id = ?
                """, (rs, row) -> new ExchangeItem(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
                        rs.getObject(3, UUID.class), rs.getLong(4), rs.getObject(5, UUID.class), rs.getObject(6, Long.class)), returnId);
    }

    private CustomerOrder lockActorAndOrder(SessionPrincipal actor, UUID orderId) {
        accounts.findByPublicIdForUpdate(actor.publicId()).orElseThrow();
        return orders.findLockedByPublicId(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("ORDER_NOT_FOUND", "Order not found."));
    }

    private PickupFulfillment lockFulfillment(CustomerOrder order, UUID locationId) {
        var fulfillment = fulfillments.findLockedByOrder(order).orElseThrow(ReturnRequestService::returnNotFound);
        if (!fulfillment.location().publicId().equals(locationId)) throw returnNotFound();
        return fulfillment;
    }

    private CurrentReturn lockReturn(UUID orderId, UUID returnId, UUID fulfillmentId) {
        var rows = jdbc.query("""
                SELECT r.kind, r.status FROM fulfillment_return_request r WITH (UPDLOCK, ROWLOCK)
                JOIN commerce_order o ON o.id = r.order_id
                JOIN pickup_fulfillment f ON f.id = r.fulfillment_id
                WHERE r.public_id = ? AND o.public_id = ? AND f.public_id = ? AND r.location_id = f.location_id
                """, (rs, row) -> new CurrentReturn(Kind.valueOf(rs.getString(1)), rs.getString(2)),
                returnId, orderId, fulfillmentId);
        if (rows.isEmpty()) throw returnNotFound();
        return rows.getFirst();
    }

    private void authorize(SessionPrincipal actor, CustomerOrder.PaymentFacts facts, Access access) {
        boolean owner = Objects.equals(facts.ownerAccountId(), actor.publicId());
        if (access == Access.CUSTOMER || (access == Access.EITHER && owner)) {
            authorization.requirePermission(actor, PermissionCode.ORDER_PLACE);
            if (!owner) throw new ResourceNotFoundException("ORDER_NOT_FOUND", "Order not found.");
        } else {
            requireStaff(actor, facts.locationId());
        }
    }

    private static Instant completedAt(PickupFulfillment fulfillment) {
        return fulfillment.fulfillmentType() == PickupFulfillment.Type.DELIVERY
                ? (fulfillment.delivered() ? fulfillment.deliveredAt() : null)
                : (fulfillment.handedOver() ? fulfillment.handedOverAt() : null);
    }

    private void requireStaff(SessionPrincipal actor, UUID locationId) {
        authorization.requirePermission(actor, PermissionCode.FULFILL_ORDER);
        authorization.requireLocationAccess(actor, locationId);
    }

    private PreviousCommand replay(SessionPrincipal actor, String key, String type, String fingerprint) {
        var prior = jdbc.query("""
                SELECT return_request_public_id, command_type, request_fingerprint
                FROM fulfillment_return_command WHERE actor_account_public_id = ? AND idempotency_key = ?
                """, (rs, row) -> new PreviousCommand(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3)),
                actor.publicId(), key);
        if (prior.isEmpty()) return null;
        var original = prior.getFirst();
        if (!type.equals(original.type()) || !fingerprint.equals(original.fingerprint())) {
            throw conflict("IDEMPOTENCY_KEY_CONFLICT", "This key was already used for another return command.");
        }
        return original;
    }

    private void recordCommand(SessionPrincipal actor, UUID orderId, UUID returnId, String key, String type,
            String fingerprint, LocalDateTime at) {
        jdbc.update("""
                INSERT INTO fulfillment_return_command
                    (public_id, order_public_id, return_request_public_id, actor_account_public_id, idempotency_key,
                     command_type, request_fingerprint, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """, UUID.randomUUID(), orderId, returnId, actor.publicId(), key, type, fingerprint, at);
    }

    private boolean hasVnpayCapture(UUID orderId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT CAST(CASE WHEN EXISTS (
                    SELECT 1 FROM commerce_order o JOIN payment p ON p.order_id = o.id
                    JOIN payment_attempt a ON a.payment_id = p.id
                    WHERE o.public_id = ? AND o.channel = 'ONLINE' AND a.provider = 'VNPAY' AND a.status = 'SUCCEEDED'
                ) THEN 1 ELSE 0 END AS bit)
                """, Boolean.class, orderId));
    }

    private Map<UUID, Long> consumedQuantities(UUID orderId) {
        return jdbc.query("""
                SELECT i.order_item_public_id, SUM(i.quantity) FROM fulfillment_return_item i
                JOIN fulfillment_return_request r ON r.id = i.return_request_id
                JOIN commerce_order o ON o.id = r.order_id
                WHERE o.public_id = ? AND r.status IN ('REQUESTED','APPROVED','RECEIVED','INSPECTED','CLOSED')
                GROUP BY i.order_item_public_id
                """, (rs, row) -> Map.entry(rs.getObject(1, UUID.class), rs.getLong(2)), orderId)
                .stream().collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    private void validateReplacement(CustomerOrder.ItemFacts item, UUID targetId) {
        var target = variants.findByPublicId(targetId).orElseThrow(ReturnRequestService::replacementIneligible);
        validateReplacement(item, target);
    }

    private void validateReplacement(CustomerOrder.ItemFacts item, ProductVariant target) {
        var original = variants.findByPublicId(item.variantId()).orElseThrow(ReturnRequestService::replacementIneligible);
        if (item.variantId().equals(target.publicId()) || !target.published() || !original.product().publicId().equals(target.product().publicId())
                || prices.findByVariant(target).filter(price -> price.amount() == item.unitPriceAmount()).isEmpty()) {
            throw replacementIneligible();
        }
    }

    private static Create validate(Create request) {
        if (request == null || request.kind() == null || request.reason() == null || request.reason().isBlank()
                || request.reason().strip().length() > 500 || request.items() == null || request.items().isEmpty()
                || request.items().size() > MAX_ITEMS) {
            throw new InvalidRequestException("INVALID_RETURN_REQUEST", "A return requires a reason and between 1 and 50 order items.");
        }
        if (request.kind() == Kind.SIZE_EXCHANGE && request.items().size() != 1) {
            throw new InvalidRequestException("INVALID_EXCHANGE_ITEM_COUNT", "A size exchange must contain exactly one original order item.");
        }
        var ids = new HashSet<UUID>();
        for (Line line : request.items()) {
            if (line == null || line.orderItemId() == null || line.quantity() <= 0 || !ids.add(line.orderItemId())
                    || (request.kind() == Kind.SIZE_EXCHANGE) != (line.targetVariantId() != null)) {
                throw new InvalidRequestException("INVALID_RETURN_ITEM", "Use distinct order items with positive quantities and a replacement variant only for exchanges.");
            }
        }
        return new Create(request.kind(), request.reason().strip(),
                request.items().stream().sorted(Comparator.comparing(Line::orderItemId)).toList());
    }

    private static List<InspectionLine> validateInspection(List<InspectionLine> lines) {
        if (lines == null || lines.isEmpty() || lines.size() > MAX_ITEMS) throw invalidInspection("Supply inspection quantities for each return item.");
        var seen = new HashSet<UUID>();
        for (var line : lines) {
            if (line == null || line.returnItemId() == null || !seen.add(line.returnItemId())
                    || line.restock() < 0 || line.damagedCustomer() < 0 || line.damagedMerchant() < 0) {
                throw invalidInspection("Inspection requires distinct return items and nonnegative quantities.");
            }
        }
        return lines.stream().sorted(Comparator.comparing(InspectionLine::returnItemId)).toList();
    }

    private static InvalidRequestException invalidInspection(String message) {
        return new InvalidRequestException("INVALID_INSPECTION", message);
    }

    private static BusinessConflictException missingBalance() {
        return conflict("RETURN_STOCK_BALANCE_MISSING", "The original inventory balance is unavailable for restock.");
    }

    private static String fingerprint(UUID orderId, Create command) {
        StringBuilder value = new StringBuilder("CREATE|").append(orderId).append('|').append(command.kind())
                .append('|').append(command.reason().length()).append(':').append(command.reason());
        for (Line line : command.items()) value.append('|').append(line.orderItemId()).append(':')
                .append(line.quantity()).append(':').append(line.targetVariantId());
        return digest(value.toString());
    }

    private static String digest(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private static String key(String raw) {
        String key = raw == null ? "" : raw.trim();
        if (key.isBlank() || key.length() > 128) {
            throw new InvalidRequestException("INVALID_IDEMPOTENCY_KEY", "An idempotency key of up to 128 characters is required.");
        }
        return key;
    }

    private static ResourceNotFoundException returnNotFound() {
        return new ResourceNotFoundException("RETURN_NOT_FOUND", "Return request not found.");
    }

    private static BusinessConflictException notEligible() {
        return conflict("RETURN_NOT_ELIGIBLE", "Only a delivered or handed-over Online VNPAY order can be returned.");
    }

    private static BusinessConflictException replacementIneligible() {
        return conflict("EXCHANGE_VARIANT_INELIGIBLE", "The replacement must be a different published variant of the same product and price.");
    }

    private static BusinessConflictException conflict(String code, String message) {
        return new BusinessConflictException(code, message);
    }
}
