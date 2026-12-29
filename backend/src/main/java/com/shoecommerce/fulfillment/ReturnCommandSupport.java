package com.shoecommerce.fulfillment;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.shoecommerce.catalog.ProductVariant;
import com.shoecommerce.catalog.ProductVariantRepository;
import com.shoecommerce.fulfillment.ReturnRequestService.Create;
import com.shoecommerce.fulfillment.ReturnRequestService.InspectionLine;
import com.shoecommerce.fulfillment.ReturnRequestService.Kind;
import com.shoecommerce.fulfillment.ReturnRequestService.Line;
import com.shoecommerce.identity.AuthorizationPolicy;
import com.shoecommerce.identity.PermissionCode;
import com.shoecommerce.identity.SessionPrincipal;
import com.shoecommerce.identity.UserAccountRepository;
import com.shoecommerce.order.CustomerOrder;
import com.shoecommerce.order.CustomerOrderRepository;
import com.shoecommerce.platform.api.BusinessConflictException;
import com.shoecommerce.platform.api.InvalidRequestException;
import com.shoecommerce.platform.api.ResourceNotFoundException;
import com.shoecommerce.pricing.VariantPriceRepository;

@Component
class ReturnCommandSupport {
    static final Duration REQUEST_WINDOW = Duration.ofDays(7);
    static final int MAX_ITEMS = 50;

    enum Access { CUSTOMER, STAFF, EITHER }
    record PreviousCommand(UUID returnId, String type, String fingerprint) { }
    record CurrentReturn(Kind kind, String status) { }

    enum Action {
        APPROVE("APPROVED", "approved"), APPROVE_EXCHANGE("APPROVED", "approved"), REJECT("REJECTED", "rejected"),
        CANCEL("CANCELLED", "cancelled"), RECEIVE("RECEIVED", "received"), RECEIVE_EXCHANGE("RECEIVED", "received");

        final String status;
        final String auditColumn;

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
    private final AuthorizationPolicy authorization;

    ReturnCommandSupport(JdbcTemplate jdbc, UserAccountRepository accounts, CustomerOrderRepository orders,
            PickupFulfillmentRepository fulfillments, ProductVariantRepository variants, VariantPriceRepository prices,
            AuthorizationPolicy authorization) {
        this.jdbc = jdbc;
        this.accounts = accounts;
        this.orders = orders;
        this.fulfillments = fulfillments;
        this.variants = variants;
        this.prices = prices;
        this.authorization = authorization;
    }

    CustomerOrder lockActorAndOrder(SessionPrincipal actor, UUID orderId) {
        accounts.findByPublicIdForUpdate(actor.publicId()).orElseThrow();
        return orders.findLockedByPublicId(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("ORDER_NOT_FOUND", "Order not found."));
    }

    PickupFulfillment lockFulfillment(CustomerOrder order, UUID locationId) {
        var fulfillment = fulfillments.findLockedByOrder(order).orElseThrow(ReturnCommandSupport::returnNotFound);
        if (!fulfillment.location().publicId().equals(locationId)) throw returnNotFound();
        return fulfillment;
    }

    CurrentReturn lockReturn(UUID orderId, UUID returnId, UUID fulfillmentId) {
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

    void authorize(SessionPrincipal actor, CustomerOrder.PaymentFacts facts, Access access) {
        boolean owner = Objects.equals(facts.ownerAccountId(), actor.publicId());
        if (access == Access.CUSTOMER || (access == Access.EITHER && owner)) {
            authorization.requirePermission(actor, PermissionCode.ORDER_PLACE);
            if (!owner) throw new ResourceNotFoundException("ORDER_NOT_FOUND", "Order not found.");
        } else {
            requireStaff(actor, facts.locationId());
        }
    }

    void requireStaff(SessionPrincipal actor, UUID locationId) {
        authorization.requirePermission(actor, PermissionCode.FULFILL_ORDER);
        authorization.requireLocationAccess(actor, locationId);
    }

    PreviousCommand replay(SessionPrincipal actor, String key, String type, String fingerprint) {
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

    void recordCommand(SessionPrincipal actor, UUID orderId, UUID returnId, String key, String type,
            String fingerprint, LocalDateTime at) {
        jdbc.update("""
                INSERT INTO fulfillment_return_command
                    (public_id, order_public_id, return_request_public_id, actor_account_public_id, idempotency_key,
                     command_type, request_fingerprint, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """, UUID.randomUUID(), orderId, returnId, actor.publicId(), key, type, fingerprint, at);
    }

    boolean hasVnpayCapture(UUID orderId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT CAST(CASE WHEN EXISTS (
                    SELECT 1 FROM commerce_order o JOIN payment p ON p.order_id = o.id
                    JOIN payment_attempt a ON a.payment_id = p.id
                    WHERE o.public_id = ? AND o.channel = 'ONLINE' AND a.provider = 'VNPAY' AND a.status = 'SUCCEEDED'
                ) THEN 1 ELSE 0 END AS bit)
                """, Boolean.class, orderId));
    }

    Map<UUID, Long> consumedQuantities(UUID orderId) {
        return jdbc.query("""
                SELECT i.order_item_public_id, SUM(i.quantity) FROM fulfillment_return_item i
                JOIN fulfillment_return_request r ON r.id = i.return_request_id
                JOIN commerce_order o ON o.id = r.order_id
                WHERE o.public_id = ? AND r.status IN ('REQUESTED','APPROVED','RECEIVED','INSPECTED','CLOSED')
                GROUP BY i.order_item_public_id
                """, (rs, row) -> Map.entry(rs.getObject(1, UUID.class), rs.getLong(2)), orderId)
                .stream().collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    void validateReplacement(CustomerOrder.ItemFacts item, UUID targetId) {
        var target = variants.findByPublicId(targetId).orElseThrow(ReturnCommandSupport::replacementIneligible);
        validateReplacement(item, target);
    }

    void validateReplacement(CustomerOrder.ItemFacts item, ProductVariant target) {
        var original = variants.findByPublicId(item.variantId()).orElseThrow(ReturnCommandSupport::replacementIneligible);
        if (item.variantId().equals(target.publicId()) || !target.published() || !original.product().publicId().equals(target.product().publicId())
                || prices.findByVariant(target).filter(price -> price.amount() == item.unitPriceAmount()).isEmpty()) {
            throw replacementIneligible();
        }
    }

    static Instant completedAt(PickupFulfillment fulfillment) {
        return fulfillment.fulfillmentType() == PickupFulfillment.Type.DELIVERY
                ? (fulfillment.delivered() ? fulfillment.deliveredAt() : null)
                : (fulfillment.handedOver() ? fulfillment.handedOverAt() : null);
    }

    static Create validate(Create request) {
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

    static List<InspectionLine> validateInspection(List<InspectionLine> lines) {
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

    static InvalidRequestException invalidInspection(String message) {
        return new InvalidRequestException("INVALID_INSPECTION", message);
    }

    static BusinessConflictException missingBalance() {
        return conflict("RETURN_STOCK_BALANCE_MISSING", "The original inventory balance is unavailable for restock.");
    }

    static String fingerprint(UUID orderId, Create command) {
        StringBuilder value = new StringBuilder("CREATE|").append(orderId).append('|').append(command.kind())
                .append('|').append(command.reason().length()).append(':').append(command.reason());
        for (Line line : command.items()) value.append('|').append(line.orderItemId()).append(':')
                .append(line.quantity()).append(':').append(line.targetVariantId());
        return digest(value.toString());
    }

    static String digest(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    static String key(String raw) {
        String key = raw == null ? "" : raw.trim();
        if (key.isBlank() || key.length() > 128) {
            throw new InvalidRequestException("INVALID_IDEMPOTENCY_KEY", "An idempotency key of up to 128 characters is required.");
        }
        return key;
    }

    static ResourceNotFoundException returnNotFound() {
        return new ResourceNotFoundException("RETURN_NOT_FOUND", "Return request not found.");
    }

    static BusinessConflictException notEligible() {
        return conflict("RETURN_NOT_ELIGIBLE", "Only a delivered or handed-over Online VNPAY order can be returned.");
    }

    static BusinessConflictException replacementIneligible() {
        return conflict("EXCHANGE_VARIANT_INELIGIBLE", "The replacement must be a different published variant of the same product and price.");
    }

    static BusinessConflictException conflict(String code, String message) {
        return new BusinessConflictException(code, message);
    }
}
