package com.shoecommerce.fulfillment;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.shoecommerce.fulfillment.ReturnCommandSupport.Access;
import com.shoecommerce.fulfillment.ReturnRequestService.EligibleItem;
import com.shoecommerce.fulfillment.ReturnRequestService.Kind;
import com.shoecommerce.fulfillment.ReturnRequestService.RefundWork;
import com.shoecommerce.fulfillment.ReturnRequestService.Replacement;
import com.shoecommerce.fulfillment.ReturnRequestService.ReturnLine;
import com.shoecommerce.fulfillment.ReturnRequestService.ReturnPage;
import com.shoecommerce.fulfillment.ReturnRequestService.ReturnView;
import com.shoecommerce.fulfillment.ReturnRequestService.WorkItem;
import com.shoecommerce.fulfillment.ReturnRequestService.WorkPage;
import com.shoecommerce.identity.AuthorizationPolicy;
import com.shoecommerce.identity.PermissionCode;
import com.shoecommerce.identity.SessionPrincipal;
import com.shoecommerce.order.CustomerOrder;
import com.shoecommerce.order.CustomerOrderRepository;
import com.shoecommerce.platform.api.InvalidRequestException;
import com.shoecommerce.platform.api.ResourceNotFoundException;

@Component
class ReturnQueryService {
    private record ReturnHeader(UUID id, Kind kind, String status, String reason, String closureReason,
            Instant createdAt, String refundStatus, String approvedAmount) { }

    private final JdbcTemplate jdbc;
    private final CustomerOrderRepository orders;
    private final PickupFulfillmentRepository fulfillments;
    private final AuthorizationPolicy authorization;
    private final Clock clock;
    private final ReturnCommandSupport support;

    ReturnQueryService(JdbcTemplate jdbc, CustomerOrderRepository orders, PickupFulfillmentRepository fulfillments,
            AuthorizationPolicy authorization, Clock clock, ReturnCommandSupport support) {
        this.jdbc = jdbc;
        this.orders = orders;
        this.fulfillments = fulfillments;
        this.authorization = authorization;
        this.clock = clock;
        this.support = support;
    }

    WorkPage queue(SessionPrincipal actor, int page, int size) {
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

    List<RefundWork> refundsForExecution(SessionPrincipal actor, UUID orderId) {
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

    ReturnPage list(SessionPrincipal actor, UUID orderId, int page, int size, Access access, UUID focus) {
        validatePage(page, size);
        var order = orders.findByPublicId(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("ORDER_NOT_FOUND", "Order not found."));
        var facts = order.paymentFacts();
        support.authorize(actor, facts, access);
        var fulfillment = fulfillments.findByOrder(order).orElse(null);
        Instant completion = fulfillment == null || !fulfillment.location().publicId().equals(facts.locationId())
                ? null : ReturnCommandSupport.completedAt(fulfillment);
        Instant deadline = completion != null && facts.paid() && support.hasVnpayCapture(orderId)
                ? completion.plus(ReturnCommandSupport.REQUEST_WINDOW) : null;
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
        var consumed = support.consumedQuantities(facts.orderId());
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
}
