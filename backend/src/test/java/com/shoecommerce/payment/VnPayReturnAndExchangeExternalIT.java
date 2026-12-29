package com.shoecommerce.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.math.BigDecimal;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.List;
import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

import com.shoecommerce.branch.ScopeAdministrationService;
import com.shoecommerce.catalog.CatalogService;
import com.shoecommerce.identity.AccountUserDetailsService;
import com.shoecommerce.identity.IdentityAdministrationService;
import com.shoecommerce.identity.RoleCode;
import com.shoecommerce.identity.SessionPrincipal;
import com.shoecommerce.identity.PermissionCode;
import com.shoecommerce.inventory.InventoryReservationService;
import com.shoecommerce.inventory.InventoryAdjustmentService;
import com.shoecommerce.inventory.InventoryReceiptService;
import com.shoecommerce.inventory.InventoryTransferService;
import com.shoecommerce.fulfillment.PickupFulfillmentService;
import com.shoecommerce.fulfillment.PickupFulfillment;
import com.shoecommerce.fulfillment.PickupFulfillmentRepository;
import com.shoecommerce.fulfillment.PickupCancellationService;
import com.shoecommerce.fulfillment.PickupCancellationTransactionService;
import com.shoecommerce.fulfillment.ReturnRequestService;
import com.shoecommerce.order.CheckoutHoldExpiryService;
import com.shoecommerce.order.CustomerOrderRepository;
import com.shoecommerce.order.CustomerOrderService;
import com.shoecommerce.order.CustomerOrder;
import com.shoecommerce.platform.api.BusinessConflictException;
import com.shoecommerce.platform.api.InvalidRequestException;
import com.shoecommerce.pricing.PriceQuoteService;
import com.shoecommerce.pricing.CartQuoteService;
import com.shoecommerce.promotion.PromotionService;
import org.slf4j.MDC;
import com.shoecommerce.platform.api.CorrelationIdFilter;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;


class VnPayReturnAndExchangeExternalIT extends VnPayExternalITSupport {
    @Test
    void pickupHandoverIsIdempotentAndLocationScoped() {
        Flow flow = paidFlow("pickup", 1);
        var pickup = fulfillments.create(flow.operations(), flow.orderId());

        String outsiderLogin = "v11-outsider-" + UUID.randomUUID() + "@example.com";
        SessionPrincipal admin = bootstrapAdmin();
        UUID outsiderId = identities.createAccount(admin, outsiderLogin, PASSWORD, RoleCode.OPERATIONS);
        UUID otherBranch = scopes.createBranch(admin, "V11-X-" + shortId(), "Other branch");
        UUID otherLocation = scopes.createLocation(admin, otherBranch, "OTHER-" + shortId(), "Other location");
        scopes.setAssignment(admin, outsiderId, otherBranch, otherLocation, true);
        SessionPrincipal outsider = principal(outsiderLogin);
        assertThatThrownBy(() -> fulfillments.prepare(outsider, pickup.id()))
                .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);

        assertThatThrownBy(() -> fulfillments.prepare(flow.operations(), pickup.id()))
                .isInstanceOf(BusinessConflictException.class);
        assertThat(fulfillments.startPicking(flow.operations(), pickup.id()).status()).isEqualTo("PICKING");
        assertThat(fulfillments.prepare(flow.operations(), pickup.id()).status()).isEqualTo("PREPARED");
        var handedOver = fulfillments.handover(flow.operations(), pickup.id(), "handover-key");
        var replay = fulfillments.handover(flow.operations(), pickup.id(), "handover-key");
        assertThat(handedOver.status()).isEqualTo("HANDED_OVER");
        assertThat(replay.handedOverAt()).isEqualTo(handedOver.handedOverAt());
        assertThat(balance(flow)).isEqualTo(new Balance(0, 0, 0));
        assertThat(reservations.readOwn(flow.customer(), flow.reservationId()).status()).isEqualTo("CONSUMED");
        assertThat(movementCount(flow, "PICKUP_HANDOVER")).isOne();
        assertThatThrownBy(() -> fulfillments.handover(flow.operations(), pickup.id(), "different-key"))
                .isInstanceOf(BusinessConflictException.class);
        assertThat(movementCount(flow, "PICKUP_HANDOVER")).isOne();
    }

    @Test
    void ownerCanRequestReturnAfterHandoverAndCannotConsumeTheSameUnitTwice() {
        Flow flow = paidFlow("return-request", 1);
        var pickup = fulfillments.create(flow.operations(), flow.orderId());
        var itemId = orders.readOwn(flow.customer(), flow.orderId()).items().getFirst().id();
        var command = new ReturnRequestService.Create(ReturnRequestService.Kind.REFUND_RETURN, "Does not fit",
                List.of(new ReturnRequestService.Line(itemId, 1, null)));
        var multipleExchangeItems = new ReturnRequestService.Create(ReturnRequestService.Kind.SIZE_EXCHANGE, "Does not fit",
                List.of(new ReturnRequestService.Line(itemId, 1, UUID.randomUUID()),
                        new ReturnRequestService.Line(UUID.randomUUID(), 1, UUID.randomUUID())));
        assertThatThrownBy(() -> returns.create(flow.customer(), flow.orderId(), "multiple-exchange", multipleExchangeItems))
                .isInstanceOfSatisfying(InvalidRequestException.class,
                        invalid -> assertThat(invalid.code()).isEqualTo("INVALID_EXCHANGE_ITEM_COUNT"));
        assertThatThrownBy(() -> returns.create(flow.customer(), flow.orderId(), "before-handover", command))
                .isInstanceOfSatisfying(BusinessConflictException.class,
                        conflict -> assertThat(conflict.code()).isEqualTo("RETURN_NOT_ELIGIBLE"));

        fulfillments.startPicking(flow.operations(), pickup.id());
        fulfillments.prepare(flow.operations(), pickup.id());
        fulfillments.handover(flow.operations(), pickup.id(), "return-request-handover");
        Balance before = balance(flow);
        int priorVoids = voidCount(flow);
        var created = returns.create(flow.customer(), flow.orderId(), "return-request", command);
        assertThat(returns.create(flow.customer(), flow.orderId(), " return-request ", command)).isEqualTo(created);
        var different = new ReturnRequestService.Create(command.kind(), "Different reason", command.items());
        assertThatThrownBy(() -> returns.create(flow.customer(), flow.orderId(), "return-request", different))
                .isInstanceOfSatisfying(BusinessConflictException.class,
                        conflict -> assertThat(conflict.code()).isEqualTo("IDEMPOTENCY_KEY_CONFLICT"));
        assertThatThrownBy(() -> returns.create(flow.customer(), flow.orderId(), "another-return", command))
                .isInstanceOfSatisfying(BusinessConflictException.class,
                        conflict -> assertThat(conflict.code()).isEqualTo("RETURN_QUANTITY_EXCEEDED"));
        assertThat(jdbc.queryForObject("SELECT status FROM fulfillment_return_request WHERE public_id = ?",
                String.class, created.returnId())).isEqualTo("REQUESTED");
        assertThat(jdbc.queryForObject("SELECT created_at FROM fulfillment_return_request WHERE public_id = ?",
                java.time.LocalDateTime.class, created.returnId())).isEqualTo(java.time.LocalDateTime.ofInstant(
                        clock.instant(), java.time.ZoneOffset.UTC));
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM fulfillment_return_item i JOIN fulfillment_return_request r ON r.id = i.return_request_id
                WHERE r.public_id = ? AND i.order_item_public_id = ? AND i.quantity = 1
                """, Integer.class, created.returnId(), itemId)).isOne();
        assertThat(balance(flow)).isEqualTo(before);
        assertThat(voidCount(flow)).isEqualTo(priorVoids);

        assertThatThrownBy(() -> returns.approveRefundReturn(flow.customer(), flow.orderId(), created.returnId(), "customer-approve"))
                .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
        assertThatThrownBy(() -> returns.receiveRefundReturn(flow.operations(), flow.orderId(), created.returnId(), "too-early"))
                .isInstanceOfSatisfying(BusinessConflictException.class,
                        conflict -> assertThat(conflict.code()).isEqualTo("RETURN_STATE_CONFLICT"));
        assertThat(returns.approveRefundReturn(flow.operations(), flow.orderId(), created.returnId(), "approve").status())
                .isEqualTo("APPROVED");
        assertThatThrownBy(() -> returns.cancel(flow.customer(), flow.orderId(), created.returnId(), "owner-cancel"))
                .isInstanceOfSatisfying(BusinessConflictException.class,
                        conflict -> assertThat(conflict.code()).isEqualTo("RETURN_STATE_CONFLICT"));
        var received = returns.receiveRefundReturn(flow.operations(), flow.orderId(), created.returnId(), "receive");
        assertThat(received.status()).isEqualTo("RECEIVED");
        assertThat(returns.receiveRefundReturn(flow.operations(), flow.orderId(), created.returnId(), "receive")).isEqualTo(received);
        assertThat(returns.approveRefundReturn(flow.operations(), flow.orderId(), created.returnId(), "approve").status())
                .isEqualTo("APPROVED");
        assertThatThrownBy(() -> jdbc.update("""
                UPDATE fulfillment_return_request SET status = 'REJECTED', approved_at = NULL,
                    rejected_at = received_at, rejected_by = received_by WHERE public_id = ?
                """, created.returnId())).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThat(balance(flow)).isEqualTo(before);
        assertThat(voidCount(flow)).isEqualTo(priorVoids);
    }

    @Test
    void inspectionRestocksOnlySellableUnitsAndStoresPaidSharesWithoutDispatchingRefund() {
        var cart = cartFlow("return-inspect", 2, null, 1_490_000L);
        results.apply(cartSuccess(cart));
        UUID orderId = cart.facts().orderId();
        var pickup = fulfillments.create(cart.operations(), orderId);
        fulfillments.startPicking(cart.operations(), pickup.id());
        fulfillments.prepare(cart.operations(), pickup.id());
        fulfillments.handover(cart.operations(), pickup.id(), "return-inspect-handover");
        var before = cartBalances(cart);
        int providerCalls = voidProvider.calls();
        var free = cart.facts().items().stream().filter(item -> item.quantity() == 1).findFirst().orElseThrow();
        var paid = cart.facts().items().stream().filter(item -> item.quantity() == 2).findFirst().orElseThrow();

        var zeroId = receivedRefundReturn(cart, free, "free");
        UUID zeroItem = returnItemId(zeroId);
        var zero = returns.inspectRefundReturn(cart.operations(), orderId, zeroId, "inspect-free",
                List.of(new ReturnRequestService.InspectionLine(zeroItem, 0, 0, 1)));
        assertThat(zero.status()).isEqualTo("CLOSED");
        assertThat(zero.approvedAmount()).isEqualByComparingTo("0");
        assertThat(jdbc.queryForObject("SELECT closure_reason FROM fulfillment_return_request WHERE public_id = ?",
                String.class, zeroId)).isEqualTo("CLOSED_ZERO_REFUND");
        assertThat(jdbc.queryForObject("SELECT approved_refund_quantity FROM fulfillment_return_item WHERE public_id = ?",
                Long.class, zeroItem)).isEqualTo(1L);
        assertThat(cartBalances(cart)).isEqualTo(before);

        var mixedId = receivedRefundReturn(cart, paid, "mixed");
        UUID mixedItem = returnItemId(mixedId);
        assertThatThrownBy(() -> returns.inspectRefundReturn(cart.operations(), orderId, mixedId, "invalid-count",
                List.of(new ReturnRequestService.InspectionLine(mixedItem, 1, 0, 0))))
                .isInstanceOfSatisfying(InvalidRequestException.class,
                        error -> assertThat(error.code()).isEqualTo("INVALID_INSPECTION"));
        assertThat(jdbc.queryForObject("SELECT status FROM fulfillment_return_request WHERE public_id = ?",
                String.class, mixedId)).isEqualTo("RECEIVED");
        assertThat(cartBalances(cart)).isEqualTo(before);

        var lines = List.of(new ReturnRequestService.InspectionLine(mixedItem, 1, 0, 1));
        var mixed = returns.inspectRefundReturn(cart.operations(), orderId, mixedId, "inspect-mixed", lines);
        assertThat(mixed.status()).isEqualTo("INSPECTED");
        assertThat(mixed.approvedAmount()).isEqualByComparingTo("1800000");
        assertThat(returns.inspectRefundReturn(cart.operations(), orderId, mixedId, "inspect-mixed", lines)).isEqualTo(mixed);
        assertThatThrownBy(() -> returns.inspectRefundReturn(cart.operations(), orderId, mixedId, "inspect-mixed",
                List.of(new ReturnRequestService.InspectionLine(mixedItem, 0, 1, 1))))
                .isInstanceOfSatisfying(BusinessConflictException.class,
                        error -> assertThat(error.code()).isEqualTo("IDEMPOTENCY_KEY_CONFLICT"));
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM inventory_stock_movement WHERE order_public_id = ? AND operation_type = 'RETURN_RESTOCK'
                    AND return_request_public_id = ? AND variant_public_id = ? AND quantity = 1
                    AND on_hand_delta = 1 AND reserved_delta = 0
                """, Integer.class, orderId, mixedId, paid.variantId())).isEqualTo(1);
        int paidIndex = cart.facts().items().indexOf(paid);
        int freeIndex = cart.facts().items().indexOf(free);
        assertThat(cartBalances(cart).get(paidIndex)).isEqualTo(new Balance(
                before.get(paidIndex).onHand() + 1, before.get(paidIndex).reserved(), before.get(paidIndex).available() + 1));
        assertThat(cartBalances(cart).get(freeIndex)).isEqualTo(before.get(freeIndex));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM payment_void_operation WHERE order_public_id = ?",
                Integer.class, orderId)).isZero();
        assertThat(voidProvider.calls()).isEqualTo(providerCalls);
    }

    private UUID returnItemId(UUID returnId) {
        return jdbc.queryForObject("""
                SELECT i.public_id FROM fulfillment_return_item i JOIN fulfillment_return_request r ON r.id = i.return_request_id
                WHERE r.public_id = ?
                """, (rs, row) -> rs.getObject(1, UUID.class), returnId);
    }

    @Test
    void inspectionCountsAClosedZeroShareAndRollsBackIfRestockCannotPost() {
        var cart = roundedReturnFixture("return-shares", 2, 1, false);
        UUID orderId = cart.facts().orderId();
        var item = cart.facts().items().getFirst();
        var first = receivedRefundReturn(cart, item, 1, "share-one");
        var second = receivedRefundReturn(cart, item, 1, "share-two");
        var zeroLines = List.of(new ReturnRequestService.InspectionLine(returnItemId(first), 0, 0, 1));
        var zero = returns.inspectRefundReturn(cart.operations(), orderId, first, "share-first", zeroLines);
        assertThat(zero.status()).isEqualTo("CLOSED");
        assertThat(zero.approvedAmount()).isEqualByComparingTo("0");
        assertThat(returns.inspectRefundReturn(cart.operations(), orderId, first, "share-first", zeroLines)).isEqualTo(zero);

        UUID secondItem = returnItemId(second);
        // Remove only this fixture's balance to put a failure after the inspection writes.
        assertThat(jdbc.update("""
                DELETE FROM inventory_balance
                WHERE variant_id = (SELECT id FROM catalog_product_variant WHERE public_id = ?)
                    AND location_id = (SELECT id FROM org_location WHERE public_id = ?)
                """, item.variantId(), item.locationId())).isEqualTo(1);
        assertThatThrownBy(() -> returns.inspectRefundReturn(cart.operations(), orderId, second, "share-second",
                List.of(new ReturnRequestService.InspectionLine(secondItem, 1, 0, 0))))
                .isInstanceOfSatisfying(BusinessConflictException.class,
                        error -> assertThat(error.code()).isEqualTo("RETURN_STOCK_BALANCE_MISSING"));
        assertThat(jdbc.queryForObject("SELECT approved_refund_amount FROM fulfillment_return_item WHERE public_id = ?",
                BigDecimal.class, secondItem)).isNull();
        assertThat(jdbc.queryForObject("SELECT status FROM fulfillment_return_request WHERE public_id = ?",
                String.class, second)).isEqualTo("RECEIVED");

        var residual = returns.inspectRefundReturn(cart.operations(), orderId, second, "share-second",
                List.of(new ReturnRequestService.InspectionLine(secondItem, 0, 0, 1)));
        assertThat(residual.status()).isEqualTo("INSPECTED");
        assertThat(residual.approvedAmount()).isEqualByComparingTo("1");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM inventory_stock_movement WHERE return_request_public_id = ?",
                Integer.class, second)).isZero();
        var full = returns.reserveRefund(cart.operations(), orderId, second, "reserve-residual");
        assertThat(full.view().amount()).isEqualByComparingTo("1");
        assertThat(jdbc.queryForObject("SELECT transaction_type FROM payment_void_attempt WHERE public_id = ?",
                String.class, full.attemptId())).isEqualTo("02");
        assertThat(full.dispatch()).isTrue();
        int before = voidProvider.calls();
        assertThat(voids.execute(full).status()).isEqualTo("SUCCEEDED");
        assertThat(returns.executeRefund(cart.operations(), orderId, second, "reserve-residual", false).amount())
                .isEqualByComparingTo("1");
        assertThat(voidProvider.calls()).isEqualTo(before + 1);
    }

    @Test
    void completesInspectedMinorUnitSharesInDifferentOrderAndRetriesOne() {
        var cart = roundedReturnFixture("return-thirds", 3, 100_001, false);
        var facts = cart.facts();
        UUID orderId = facts.orderId();
        var item = facts.items().getFirst();
        List<UUID> requests = new ArrayList<>();
        List<BigDecimal> shares = new ArrayList<>();
        for (int index = 0; index < 3; index++) {
            UUID request = receivedRefundReturn(cart, item, 1, "part-" + index);
            requests.add(request);
            shares.add(returns.inspectRefundReturn(cart.operations(), orderId, request, "inspect-part-" + index,
                    List.of(new ReturnRequestService.InspectionLine(returnItemId(request), 0, 0, 1))).approvedAmount());
        }
        assertThat(shares).containsExactly(new BigDecimal("33333"), new BigDecimal("33334"), new BigDecimal("33334"));
        for (int index : List.of(2, 0, 1)) {
            if (index == 0) voidProvider.next(VoidProvider.Outcome.DEFINITIVE_FAILED);
            var result = returns.executeRefund(cart.operations(), orderId, requests.get(index), "refund-part-" + index, false);
            if (index == 0) {
                assertThat(result.status()).isEqualTo("FAILED_RETRYABLE");
                result = returns.executeRefund(cart.operations(), orderId, requests.get(index), "retry-part-" + index, true);
                assertThat(result.generation()).isEqualTo(2);
            }
            assertThat(result.status()).isEqualTo("SUCCEEDED");
            assertThat(result.amount()).isEqualByComparingTo(shares.get(index));
        }
        assertThat(jdbc.queryForObject("""
                SELECT SUM(e.amount) FROM payment_reversal_component_effect e JOIN payment_void_operation o ON o.id = e.void_operation_id
                WHERE o.order_public_id = ? AND e.status = 'SUCCEEDED'
                """, BigDecimal.class, orderId)).isEqualByComparingTo("100001");
    }

    @Test
    void settlesMixedReturnWithoutAllocatingItsZeroShare() {
        var cart = roundedReturnFixture("return-mixed", 2, 2, true);
        var facts = cart.facts();
        UUID orderId = facts.orderId();
        List<ReturnRequestService.Line> lines = facts.items().stream().map(item ->
                new ReturnRequestService.Line(item.orderItemId(), 1, null)).toList();
        UUID request = receivedRefundReturn(cart, lines, "mixed-share");
        var recordedLines = jdbc.query("""
                SELECT i.public_id FROM fulfillment_return_item i JOIN fulfillment_return_request r ON r.id = i.return_request_id
                WHERE r.public_id = ? ORDER BY i.id
                """, (row, index) -> new ReturnRequestService.InspectionLine(row.getObject(1, UUID.class), 0, 0, 1), request);
        var inspection = returns.inspectRefundReturn(cart.operations(), orderId, request, "mixed-share-inspection", recordedLines);
        assertThat(inspection.approvedAmount()).isEqualByComparingTo("1");
        assertThat(jdbc.queryForList("""
                SELECT i.approved_refund_amount FROM fulfillment_return_item i JOIN fulfillment_return_request r ON r.id = i.return_request_id
                WHERE r.public_id = ?
                """, BigDecimal.class, request)).containsExactlyInAnyOrder(BigDecimal.ZERO, BigDecimal.ONE);
        var refund = returns.executeRefund(cart.operations(), orderId, request, "mixed-share-refund", false);
        assertThat(refund.status()).isEqualTo("SUCCEEDED");
        assertThat(refund.allocationStatuses()).containsExactly("SUCCEEDED");
        assertThat(returns.inspectRefundReturn(cart.operations(), orderId, request, "mixed-share-inspection", recordedLines))
                .isEqualTo(inspection);
    }

    private CartFlow roundedReturnFixture(String prefix, int quantity, long paid, boolean mixed) {
        var setup = pending(prefix, 8);
        orders.cancelOwn(setup.customer(), setup.order().id());
        List<CartQuoteService.LineRequest> lines = new ArrayList<>();
        lines.add(new CartQuoteService.LineRequest(setup.variantId(), quantity));
        if (mixed) {
            UUID product = catalog.createProduct(setup.operations(), "Mixed rounding companion");
            UUID variant = catalog.createVariant(setup.operations(), product, "ROUND-" + shortId(), "44", "Ink");
            catalog.setPrice(setup.operations(), variant, 125_000);
            adjustments.adjust(setup.operations(), variant, setup.locationId(), 2, "Rounding fixture", "rounding-stock");
            catalog.publish(setup.operations(), variant);
            lines.add(new CartQuoteService.LineRequest(variant, 1));
        }
        UUID family = UUID.randomUUID();
        String voucher = "ROUND-" + shortId().toUpperCase(java.util.Locale.ROOT);
        jdbc.update("""
                INSERT INTO promotion_family(public_id, acquisition_mode, normalized_code, is_publicly_discoverable, created_at)
                VALUES (?, 'CODE', ?, 0, ?)
                """, family, voucher, Timestamp.from(clock.instant()));
        voucherRevision(setup.customer(), family, 1, 125_000L * (quantity + (mixed ? 1 : 0)) - paid, null);
        var quote = cartPricing.quote(setup.customer(), lines, null, PromotionService.VoucherSelection.code(voucher));
        var order = orders.checkoutCart(setup.customer(), quote.id(), lines, "rounding-checkout");
        var facts = transactions.execute(status -> orderRepository.findLockedByPublicId(order.id()).orElseThrow().paymentFacts());
        assertThat(facts.totalAmount()).isEqualTo(paid);
        var attempt = payments.initiate(setup.customer(), order.id(), "rounding-pay").attempt();
        var cart = new CartFlow(setup.customer(), setup.operations(), facts, attempt);
        results.apply(cartSuccess(cart));
        var pickup = fulfillments.create(cart.operations(), order.id());
        fulfillments.startPicking(cart.operations(), pickup.id());
        fulfillments.prepare(cart.operations(), pickup.id());
        fulfillments.handover(cart.operations(), pickup.id(), "rounding-handover");
        return cart;
    }

    @Test
    void refundReservationUsesInspectedSharesAndRetryKeepsOriginalTuples() throws Exception {
        var cart = cartFlow("refund-reserve", 3, null, 1_490_000L);
        results.apply(cartSuccess(cart));
        UUID orderId = cart.facts().orderId();
        var pickup = fulfillments.create(cart.operations(), orderId);
        fulfillments.startPicking(cart.operations(), pickup.id());
        fulfillments.prepare(cart.operations(), pickup.id());
        fulfillments.handover(cart.operations(), pickup.id(), "refund-reserve-handover");
        var paid = cart.facts().items().stream().filter(item -> item.quantity() == 2).findFirst().orElseThrow();
        UUID first = receivedRefundReturn(cart, paid, 1, "reserve-one");
        UUID second = receivedRefundReturn(cart, paid, 1, "reserve-two");
        UUID firstItem = returnItemId(first);
        UUID secondItem = returnItemId(second);
        returns.inspectRefundReturn(cart.operations(), orderId, first, "inspect-first",
                List.of(new ReturnRequestService.InspectionLine(firstItem, 0, 0, 1)));
        returns.inspectRefundReturn(cart.operations(), orderId, second, "inspect-second",
                List.of(new ReturnRequestService.InspectionLine(secondItem, 0, 0, 1)));

        int calls = voidProvider.calls();
        var initial = returns.reserveRefund(cart.operations(), orderId, first, "reserve-first");
        assertThat(initial.view().amount()).isEqualByComparingTo("900000");
        assertThat(initial.dispatch()).isTrue();
        assertThat(returns.reserveRefund(cart.operations(), orderId, first, "reserve-first").attemptId())
                .isEqualTo(initial.attemptId());
        assertThatThrownBy(() -> returns.reserveRefund(cart.operations(), orderId, second, "reserve-first"))
                .isInstanceOfSatisfying(BusinessConflictException.class,
                        error -> assertThat(error.code()).isEqualTo("IDEMPOTENCY_KEY_CONFLICT"));
        assertThatThrownBy(() -> returns.reserveRefundRetry(cart.operations(), orderId, first, "reserve-first"))
                .isInstanceOfSatisfying(BusinessConflictException.class,
                        error -> assertThat(error.code()).isEqualTo("IDEMPOTENCY_KEY_CONFLICT"));
        assertThatThrownBy(() -> returns.reserveRefundRetry(cart.operations(), orderId, first, "retry-first"))
                .isInstanceOfSatisfying(BusinessConflictException.class,
                        error -> assertThat(error.code()).isEqualTo("REFUND_RETRY_BLOCKED"));

        // Simulate an inconsistent inspected share to prove the shared capture fence.
        jdbc.update("UPDATE fulfillment_return_item SET approved_refund_amount = 1000000 WHERE public_id = ?", secondItem);
        assertThatThrownBy(() -> returns.reserveRefund(cart.operations(), orderId, second, "reserve-second"))
                .isInstanceOfSatisfying(BusinessConflictException.class,
                        error -> assertThat(error.code()).isEqualTo("REFUND_CAPACITY_EXCEEDED"));
        jdbc.update("UPDATE fulfillment_return_item SET approved_refund_amount = 900000 WHERE public_id = ?", secondItem);
        var secondReservation = returns.reserveRefund(cart.operations(), orderId, second, "reserve-second");
        assertThat(secondReservation.view().amount()).isEqualByComparingTo("900000");
        assertThat(jdbc.queryForObject("SELECT transaction_type FROM payment_void_attempt WHERE public_id = ?",
                String.class, secondReservation.attemptId())).isEqualTo("03");

        voidProvider.next(VoidProvider.Outcome.DEFINITIVE_FAILED);
        try (var executor = Executors.newFixedThreadPool(2)) {
            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch start = new CountDownLatch(1);
            var firstDispatch = executor.submit(() -> race(ready, start, () -> voids.execute(initial)));
            var secondDispatch = executor.submit(() -> race(ready, start, () -> voids.execute(initial)));
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            assertThat(firstDispatch.get(15, TimeUnit.SECONDS)).isInstanceOf(VoidService.VoidView.class);
            assertThat(secondDispatch.get(15, TimeUnit.SECONDS)).isInstanceOf(VoidService.VoidView.class);
        }
        assertThat(voidProvider.calls()).isEqualTo(calls + 1);
        assertThat(voids.execute(returns.reserveRefund(cart.operations(), orderId, first, "reserve-first")).status())
                .isEqualTo("FAILED_RETRYABLE");
        var retry = returns.reserveRefundRetry(cart.operations(), orderId, first, "retry-first");
        assertThat(retry.operationId()).isEqualTo(initial.operationId());
        assertThat(retry.view().generation()).isEqualTo(2);
        assertThat(retry.view().amount()).isEqualByComparingTo("900000");
        assertThat(returns.reserveRefundRetry(cart.operations(), orderId, first, "retry-first").attemptId())
                .isEqualTo(retry.attemptId());
        var thirdLine = cart.facts().items().stream().filter(item -> item.totalAmount() == 400_000).findFirst().orElseThrow();
        UUID third = receivedRefundReturn(cart, thirdLine, 1, "reserve-three");
        returns.inspectRefundReturn(cart.operations(), orderId, third, "inspect-third",
                List.of(new ReturnRequestService.InspectionLine(returnItemId(third), 0, 0, 1)));
        assertThatThrownBy(() -> returns.reserveRefund(cart.operations(), orderId, third, "retry-first"))
                .isInstanceOfSatisfying(BusinessConflictException.class,
                        error -> assertThat(error.code()).isEqualTo("IDEMPOTENCY_KEY_CONFLICT"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM payment_void_operation WHERE return_request_public_id = ?",
                Integer.class, third)).isZero();
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM payment_void_allocation a JOIN payment_void_attempt t ON t.id = a.void_attempt_id
                WHERE t.public_id IN (?, ?) AND a.component_public_id = ? AND a.component_type = 'ORDER_ITEM'
                    AND a.quantity = 1 AND a.amount = 900000 AND t.transaction_type = '03'
                """, Integer.class, initial.attemptId(), retry.attemptId(), paid.orderItemId())).isEqualTo(2);
        assertThat(voids.execute(retry).status()).isEqualTo("SUCCEEDED");
        assertThat(voids.execute(retry).status()).isEqualTo("SUCCEEDED");
        assertThat(voidProvider.calls()).isEqualTo(calls + 2);
        assertThat(jdbc.queryForObject("SELECT closure_reason FROM fulfillment_return_request WHERE public_id = ?",
                String.class, first)).isEqualTo("REFUND_COMPLETED");

        String ownedNumber = jdbc.queryForObject("SELECT provider_transaction_no FROM payment_void_attempt WHERE public_id = ?",
                String.class, retry.attemptId());
        var duplicateEvidence = new VoidProvider.Result(VoidProvider.Outcome.SUCCEEDED, "other-response", "00", "00",
                ownedNumber, "a".repeat(64));
        assertThat(voidResults.claimRefund(orderId, second, secondReservation.operationId(), secondReservation.attemptId()))
                .isNotNull();
        voidResults.recordRefund(orderId, second, secondReservation.operationId(), secondReservation.attemptId(), duplicateEvidence);
        voidResults.recordRefund(orderId, second, secondReservation.operationId(), secondReservation.attemptId(), duplicateEvidence);
        assertThat(voids.execute(secondReservation).status()).isEqualTo("PROCESSING");
        assertThat(voidProvider.calls()).isEqualTo(calls + 2);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM payment_refund_evidence_conflict WHERE void_attempt_public_id = ?
                    AND resolved_at IS NULL AND provider_transaction_no = ?
                """, Integer.class, secondReservation.attemptId(), ownedNumber)).isOne();
        assertThatThrownBy(() -> returns.reserveRefund(cart.operations(), orderId, third, "third-after-conflict"))
                .isInstanceOfSatisfying(BusinessConflictException.class,
                        error -> assertThat(error.code()).isEqualTo("REVERSAL_RECONCILIATION_REQUIRED"));
    }

    @Test
    void manualRefundReconciliationHonorsGraceAndMatchesLateSettlementIdentity() {
        var fixture = inspectedRefund("refund-manual");
        var reversal = fixture.reversal();
        UUID orderId = fixture.flow().orderId();
        UUID returnId = fixture.returnId();
        int calls = voidProvider.calls();
        var dispatch = voidResults.claimRefund(orderId, returnId, reversal.operationId(), reversal.attemptId());
        assertThat(dispatch).isNotNull();
        assertThat(jdbc.queryForObject("SELECT dispatch_merchant_code FROM payment_void_attempt WHERE public_id = ?",
                String.class, reversal.attemptId())).isEqualTo("TESTTMNCODE");
        String originalNumber = Long.toUnsignedString(UUID.randomUUID().getLeastSignificantBits());
        String differentNumber = Long.toUnsignedString(UUID.randomUUID().getLeastSignificantBits());
        var evidence = settlementEvidence(dispatch, RefundReconciliationService.Outcome.SUCCEEDED,
                originalNumber, "a".repeat(64));
        assertThatThrownBy(() -> refundReconciliation.reconcile(orderId, returnId, reversal.operationId(), reversal.attemptId(),
                fixture.flow().operations(), "manual", evidence))
                .isInstanceOfSatisfying(BusinessConflictException.class,
                        error -> assertThat(error.code()).isEqualTo("REFUND_RECONCILE_TOO_EARLY"));
        clock.set(clock.instant().plusSeconds(120));
        assertThatThrownBy(() -> refundReconciliation.reconcile(orderId, returnId, reversal.operationId(), reversal.attemptId(),
                fixture.flow().customer(), "manual", evidence)).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
        var wrongMerchant = new RefundReconciliationService.Evidence(evidence.outcome(), "OTHER",
                evidence.captureReference(), evidence.merchantRequestReference(), evidence.reversalType(), evidence.amountVnd(),
                evidence.settlementReference(), evidence.evidenceHash());
        assertThatThrownBy(() -> refundReconciliation.reconcile(orderId, returnId, reversal.operationId(), reversal.attemptId(),
                fixture.flow().operations(), "manual", wrongMerchant))
                .isInstanceOfSatisfying(BusinessConflictException.class,
                        error -> assertThat(error.code()).isEqualTo("REFUND_EVIDENCE_MISMATCH"));
        var resolution = refundReconciliation.reconcile(orderId, returnId, reversal.operationId(), reversal.attemptId(),
                fixture.flow().operations(), "manual", evidence);
        assertThat(resolution.outcome()).isEqualTo(RefundReconciliationService.Outcome.SUCCEEDED);
        assertThat(refundReconciliation.reconcile(orderId, returnId, reversal.operationId(), reversal.attemptId(),
                fixture.flow().operations(), "manual", evidence)).isEqualTo(resolution);
        var changed = settlementEvidence(dispatch, evidence.outcome(), differentNumber, evidence.evidenceHash());
        assertThatThrownBy(() -> refundReconciliation.reconcile(orderId, returnId, reversal.operationId(), reversal.attemptId(),
                fixture.flow().operations(), "manual", changed))
                .isInstanceOfSatisfying(BusinessConflictException.class,
                        error -> assertThat(error.code()).isEqualTo("IDEMPOTENCY_KEY_CONFLICT"));
        assertThat(jdbc.queryForObject("SELECT closed_by FROM fulfillment_return_request WHERE public_id = ?",
                UUID.class, returnId)).isEqualTo(fixture.flow().operations().publicId());
        assertThat(returnEvents(orderId, reversal.operationId())).containsExactly("REFUND_COMPLETED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM payment_refund_reconciliation_command WHERE void_attempt_public_id = ?",
                Integer.class, reversal.attemptId())).isOne();

        var matching = new VoidProvider.Result(VoidProvider.Outcome.SUCCEEDED, "same", "00", "00", originalNumber, "b".repeat(64));
        var different = new VoidProvider.Result(VoidProvider.Outcome.SUCCEEDED, "different", "00", "00", differentNumber, "c".repeat(64));
        voidResults.recordRefund(orderId, returnId, reversal.operationId(), reversal.attemptId(), matching);
        assertThat(refundConflicts(reversal.attemptId())).isZero();
        voidResults.recordRefund(orderId, returnId, reversal.operationId(), reversal.attemptId(), different);
        voidResults.recordRefund(orderId, returnId, reversal.operationId(), reversal.attemptId(), different);
        assertThat(refundConflicts(reversal.attemptId())).isOne();
        assertThat(voids.execute(reversal).status()).isEqualTo("SUCCEEDED");
        assertThat(voidProvider.calls()).isEqualTo(calls);
    }

    @Test
    void storedProviderSuccessCommitsBeforeContradictoryManualReconciliationIsRejected() {
        var fixture = inspectedRefund("refund-stored-proof");
        var reversal = fixture.reversal();
        UUID orderId = fixture.flow().orderId(), returnId = fixture.returnId();
        var dispatch = voidResults.claimRefund(orderId, returnId, reversal.operationId(), reversal.attemptId());
        assertThat(dispatch).isNotNull();
        voidResults.recordRefund(orderId, returnId, reversal.operationId(), reversal.attemptId(),
                new VoidProvider.Result(VoidProvider.Outcome.SUCCEEDED, "settled", "00", "00", "794103103", "d".repeat(64)));
        var contradicts = settlementEvidence(dispatch, RefundReconciliationService.Outcome.DEFINITIVE_FAILED,
                "signed-statement", "e".repeat(64));
        assertThatThrownBy(() -> refundReconciliation.reconcile(orderId, returnId, reversal.operationId(), reversal.attemptId(),
                fixture.flow().operations(), "contradicts", contradicts))
                .isInstanceOfSatisfying(BusinessConflictException.class,
                        error -> assertThat(error.code()).isEqualTo("REFUND_ALREADY_RESOLVED"));
        assertThat(jdbc.queryForObject("SELECT closure_reason FROM fulfillment_return_request WHERE public_id = ?",
                String.class, returnId)).isEqualTo("REFUND_COMPLETED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM payment_refund_reconciliation_command WHERE void_attempt_public_id = ?",
                Integer.class, reversal.attemptId())).isZero();
    }

    private int refundConflicts(UUID attemptId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM payment_refund_evidence_conflict WHERE void_attempt_public_id = ?",
                Integer.class, attemptId);
    }

    @Test
    void returnHttpEnforcesOwnershipScopeAndCompletesCustomerRefund() throws Exception {
        var fixture = exchangeFixture("http-return", 1);
        var cart = fixture.cart();
        UUID orderId = cart.facts().orderId();
        String customerPath = "/api/v1/orders/" + orderId + "/returns";
        String operationsPath = "/api/v1/operations/fulfillments/" + orderId + "/returns";
        Browser owner = loggedIn(cart.customer());
        Browser operations = loggedIn(cart.operations());
        Browser outsider = new Browser();
        String outsiderLogin = "return-outside-" + shortId() + "@example.com";
        identities.createAccount(bootstrapAdmin(), outsiderLogin, PASSWORD, RoleCode.CUSTOMER);
        login(outsider, outsiderLogin);
        Browser unscoped = new Browser();
        String unscopedLogin = "return-unscoped-" + shortId() + "@example.com";
        identities.createAccount(bootstrapAdmin(), unscopedLogin, PASSWORD, RoleCode.OPERATIONS);
        login(unscoped, unscopedLogin);
        assertThat(getPublic(customerPath).statusCode()).isEqualTo(401);
        assertThat(getAs(outsider, customerPath).statusCode()).isEqualTo(404);
        assertThat(getAs(unscoped, operationsPath).statusCode()).isEqualTo(403);
        String queuePath = "/api/v1/operations/returns";
        assertThat(getAs(owner, queuePath).statusCode()).isEqualTo(403);
        assertThat(json.readTree(getAs(unscoped, queuePath).body()).path("items").isEmpty()).isTrue();
        assertThat(getAs(operations, queuePath + "?size=51").statusCode()).isEqualTo(400);

        var eligibility = json.readTree(getAs(owner, customerPath).body());
        assertThat(eligibility.path("requestUntil").asString()).isNotBlank();
        assertThat(eligibility.path("items").toString()).contains(fixture.target().toString());
        String request = json.writeValueAsString(Map.of("kind", "REFUND_RETURN", "reason", "Size does not fit",
                "items", List.of(Map.of("orderItemId", fixture.original().orderItemId(), "quantity", 1))));
        assertThat(owner.client.send(HttpRequest.newBuilder(uri(customerPath)).header("Content-Type", "application/json")
                .header("Idempotency-Key", "return-http").POST(HttpRequest.BodyPublishers.ofString(request)).build(),
                HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(403);
        assertThat(postReturn(outsider, customerPath, "return-http", request).statusCode()).isEqualTo(404);
        var created = postReturn(owner, customerPath, "return-http", request);
        assertThat(created.statusCode()).isEqualTo(201);
        String returnId = json.readTree(created.body()).path("returnId").asString();
        var work = json.readTree(getAs(operations, queuePath + "?size=1").body()).path("items").get(0);
        assertThat(work.path("returnId").asString()).isEqualTo(returnId);
        assertThat(work.path("orderId").asString()).isEqualTo(orderId.toString());
        assertThat(work.has("reason")).isFalse();
        var replay = postReturn(owner, customerPath, "return-http", request);
        assertThat(replay.statusCode()).isEqualTo(201);
        assertThat(replay.body()).isEqualTo(created.body());
        var secondCreated = postReturn(owner, customerPath, "return-http-second", request);
        assertThat(secondCreated.statusCode()).isEqualTo(201);
        String secondId = json.readTree(secondCreated.body()).path("returnId").asString();
        var queueFirst = json.readTree(getAs(operations, queuePath + "?size=1").body());
        assertThat(queueFirst.path("hasMore").asBoolean()).isTrue();
        assertThat(queueFirst.path("items").get(0).path("returnId").asString()).isEqualTo(returnId);
        var queueSecond = json.readTree(getAs(operations, queuePath + "?size=1&page=1").body());
        assertThat(queueSecond.path("hasMore").asBoolean()).isFalse();
        assertThat(queueSecond.path("items").get(0).path("returnId").asString()).isEqualTo(secondId);
        assertThat(json.readTree(getAs(operations, operationsPath + "?size=1").body()).path("returns").get(0)
                .path("returnId").asString()).isEqualTo(secondId);
        var focused = json.readTree(getAs(operations, operationsPath + "?size=1&focus=" + returnId).body()).path("returns").get(0);
        assertThat(focused.path("returnId").asString()).isEqualTo(returnId);
        assertThat(postReturn(owner, customerPath + "/" + secondId + "/cancel", "cancel-second", null).statusCode()).isEqualTo(200);
        String itemId = focused.path("items").get(0).path("returnItemId").asString();
        String command = operationsPath + "/" + returnId;
        assertThat(postReturn(owner, command + "/approve", "approve", null).statusCode()).isEqualTo(403);
        assertThat(postReturn(operations, command + "/approve", "approve", null).statusCode()).isEqualTo(200);
        assertThat(postReturn(owner, customerPath + "/" + returnId + "/cancel", "cancel", null).statusCode()).isEqualTo(409);
        assertThat(postReturn(operations, command + "/receive", "receive", null).statusCode()).isEqualTo(200);
        String inspection = json.writeValueAsString(Map.of("items", List.of(Map.of("returnItemId", itemId,
                "restock", 1, "damagedCustomer", 0, "damagedMerchant", 0))));
        assertThat(postReturn(operations, command + "/inspect", "inspect", inspection).statusCode()).isEqualTo(200);
        Browser executor = scopedFinanceActor(cart.facts(), PermissionCode.ORDER_CANCEL);
        Browser reconciler = scopedFinanceActor(cart.facts(), PermissionCode.PAYMENT_RECONCILE);
        assertThat(getAs(executor, operationsPath).statusCode()).isEqualTo(403);
        assertThat(getAs(reconciler, operationsPath).statusCode()).isEqualTo(403);
        assertThat(getAs(unscoped, operationsPath + "/refunds").statusCode()).isEqualTo(403);
        assertThat(getAs(reconciler, operationsPath + "/refunds").statusCode()).isEqualTo(403);
        assertThat(postReturn(reconciler, command + "/refund", "refund-unauthorized", null).statusCode()).isEqualTo(403);
        assertThat(getAs(executor, "/api/v1/operations/fulfillments/" + orderId + "/reversal-review").statusCode()).isEqualTo(403);
        assertThat(getAs(reconciler, "/api/v1/operations/fulfillments/" + orderId + "/reversal-review").statusCode()).isEqualTo(200);
        var payable = getAs(executor, operationsPath + "/refunds");
        assertThat(payable.statusCode()).isEqualTo(200);
        assertThat(json.readTree(payable.body()).get(0).path("returnId").asString()).isEqualTo(returnId);
        int calls = voidProvider.calls();
        var refund = postReturn(executor, command + "/refund", "refund-http", null);
        assertThat(refund.statusCode()).isEqualTo(200);
        assertThat(json.readTree(refund.body()).path("status").asString()).isEqualTo("SUCCEEDED");
        assertThat(returnEvents(orderId, UUID.fromString(returnId))).containsExactlyInAnyOrder(
                "RETURN_REQUESTED", "RETURN_APPROVED", "RETURN_RECEIVED", "RETURN_INSPECTED");
        assertThat(returnEvents(orderId, UUID.fromString(secondId))).containsExactlyInAnyOrder("RETURN_REQUESTED", "RETURN_CANCELLED");
        assertThat(postReturn(executor, command + "/refund", "refund-http", null).statusCode()).isEqualTo(200);
        assertThat(returnEvents(orderId, UUID.fromString(json.readTree(refund.body()).path("operationId").asString())))
                .containsExactly("REFUND_COMPLETED");
        assertThat(voidProvider.calls()).isEqualTo(calls + 1);
        var history = json.readTree(getAs(owner, customerPath).body()).path("returns").get(1);
        assertThat(history.path("closureReason").asString()).isEqualTo("REFUND_COMPLETED");
        assertThat(history.path("approvedRefundAmount").isString()).isTrue();
        assertThat(history.has("attemptId")).isFalse();
        assertThat(json.readTree(getAs(operations, queuePath).body()).path("items").isEmpty()).isTrue();
        var workOrder = json.readTree(getAs(operations, "/api/v1/operations/fulfillments/" + orderId).body());
        assertThat(workOrder.path("financialVoidStatus").isNull()).isTrue();
        assertThat(workOrder.path("itemCount").asInt()).isEqualTo(cart.facts().items().size());
    }

    @Test
    void returnHttpSupportsStaffExchangeAndCancellationBoundaries() throws Exception {
        var fixture = exchangeFixture("http-change", 1);
        var cart = fixture.cart();
        UUID orderId = cart.facts().orderId();
        String operationsPath = "/api/v1/operations/fulfillments/" + orderId + "/returns";
        Browser owner = loggedIn(cart.customer());
        Browser operations = loggedIn(cart.operations());
        String request = json.writeValueAsString(fixture.request(1));
        var created = postReturn(operations, operationsPath, "exchange-http", request);
        assertThat(created.statusCode()).isEqualTo(201);
        String returnId = json.readTree(created.body()).path("returnId").asString();
        String command = operationsPath + "/" + returnId;
        assertThat(postReturn(operations, command + "/approve", "approve-wrong-kind", null).statusCode()).isEqualTo(409);
        assertThat(postReturn(operations, command + "/approve-exchange", "approve-change", null).statusCode()).isEqualTo(200);
        String ownerPath = "/api/v1/orders/" + orderId + "/returns";
        var row = json.readTree(getAs(owner, ownerPath).body()).path("returns").get(0);
        assertThat(row.path("exchangeHeldUntil").asString()).isNotBlank();
        assertThat(row.path("items").get(0).path("targetSize").asString()).isEqualTo("45");
        assertThat(postReturn(operations, command + "/receive-exchange", "receive-change", null).statusCode()).isEqualTo(200);
        String itemId = row.path("items").get(0).path("returnItemId").asString();
        String inspection = json.writeValueAsString(Map.of("items", List.of(Map.of("returnItemId", itemId,
                "restock", 1, "damagedCustomer", 0, "damagedMerchant", 0))));
        assertThat(postReturn(operations, command + "/inspect-exchange", "inspect-change", inspection).statusCode()).isEqualTo(200);
        assertThat(postReturn(operations, command + "/issue-exchange", "issue-change", null).statusCode()).isEqualTo(200);
        assertThat(json.readTree(getAs(owner, ownerPath).body()).path("returns").get(0).path("closureReason").asString())
                .isEqualTo("EXCHANGE_ISSUED");

        var pending = postReturn(owner, ownerPath, "return-to-cancel", json.writeValueAsString(Map.of("kind", "REFUND_RETURN",
                "reason", "Changed my mind", "items", List.of(Map.of("orderItemId", fixture.original().orderItemId(), "quantity", 1)))));
        assertThat(pending.statusCode()).isEqualTo(201);
        String cancelId = json.readTree(pending.body()).path("returnId").asString();
        var cancelled = postReturn(owner, ownerPath + "/" + cancelId + "/cancel", "cancel-own", null);
        assertThat(cancelled.statusCode()).isEqualTo(200);
        assertThat(json.readTree(cancelled.body()).path("status").asString()).isEqualTo("CANCELLED");
    }

    private Browser scopedFinanceActor(CustomerOrder.PaymentFacts facts, PermissionCode permission) throws Exception {
        var admin = bootstrapAdmin();
        String login = "returns-finance-" + shortId() + "@example.com";
        UUID id = identities.createAccount(admin, login, PASSWORD, RoleCode.CASHIER);
        identities.setDirectPermission(admin, id, permission, true);
        scopes.setAssignment(admin, id, facts.responsibleBranchId(), facts.locationId(), true);
        return loggedIn(principal(login));
    }

    private HttpResponse<String> getAs(Browser browser, String path) throws Exception {
        return browser.client.send(HttpRequest.newBuilder(uri(path)).GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void resolvesSupersededRefundConflictOnlyWithCompleteProof(boolean replacementClaimed) {
        var fixture = inspectedRefund("res-old-" + replacementClaimed);
        var first = fixture.reversal();
        UUID orderId = fixture.flow().orderId(), returnId = fixture.returnId();
        var actor = fixture.flow().operations();
        var dispatched = voidResults.claimRefund(orderId, returnId, first.operationId(), first.attemptId());
        clock.set(clock.instant().plusSeconds(120));
        refundReconciliation.reconcile(orderId, returnId, first.operationId(), first.attemptId(), actor, "first-failed",
                settlementEvidence(dispatched, RefundReconciliationService.Outcome.DEFINITIVE_FAILED, "provider-failure", "a".repeat(64)));
        var replacement = returns.reserveRefundRetry(actor, orderId, returnId, "replacement-refund");
        if (replacementClaimed) {
            assertThat(voidResults.claimRefund(orderId, returnId, replacement.operationId(), replacement.attemptId())).isNotNull();
        }
        String originalSettlement = Long.toUnsignedString(UUID.randomUUID().getLeastSignificantBits());
        String successEvidence = "b".repeat(64), failureEvidence = "c".repeat(64);
        voidResults.recordRefund(orderId, returnId, first.operationId(), first.attemptId(),
                new VoidProvider.Result(VoidProvider.Outcome.SUCCEEDED, "late-original", "00", "00", originalSettlement, successEvidence));
        int calls = voidProvider.calls();
        Map<UUID, String> evidence = new LinkedHashMap<>();
        if (replacementClaimed) {
            assertThatThrownBy(() -> conflictResolutions.resolve(actor, orderId, "resolve-payment", Map.of(first.attemptId(), successEvidence)))
                    .isInstanceOfSatisfying(BusinessConflictException.class,
                            error -> assertThat(error.code()).isEqualTo("REVERSAL_RESOLUTION_INCOMPLETE"));
            assertThat(refundConflicts(first.attemptId())).isOne();
            voidResults.recordRefund(orderId, returnId, replacement.operationId(), replacement.attemptId(),
                    new VoidProvider.Result(VoidProvider.Outcome.DEFINITIVE_FAILED, "replacement-failed", "00", "09", null, failureEvidence));
            evidence.put(replacement.attemptId(), failureEvidence);
        } else {
            assertThat(voidResults.claimRefund(orderId, returnId, replacement.operationId(), replacement.attemptId())).isNull();
        }
        evidence.put(first.attemptId(), successEvidence);
        UUID resolution = conflictResolutions.resolve(actor, orderId, "resolve-payment", evidence);
        assertThat(conflictResolutions.resolve(actor, orderId, "resolve-payment", evidence)).isEqualTo(resolution);
        assertThat(returnEvents(orderId, first.operationId())).containsExactly("REFUND_COMPLETED");
        assertThatThrownBy(() -> conflictResolutions.resolve(actor, orderId, "resolve-payment", Map.of()))
                .isInstanceOfSatisfying(BusinessConflictException.class,
                        error -> assertThat(error.code()).isEqualTo("IDEMPOTENCY_KEY_CONFLICT"));
        assertThat(jdbc.queryForObject("SELECT status FROM payment_void_attempt WHERE public_id = ?", String.class,
                first.attemptId())).isEqualTo("DEFINITIVE_FAILED");
        assertThat(jdbc.queryForObject("SELECT closure_reason FROM fulfillment_return_request WHERE public_id = ?", String.class,
                returnId)).isEqualTo("REFUND_COMPLETED");
        assertThat(jdbc.queryForObject("""
                SELECT d.source FROM payment_reversal_conflict_decision d
                JOIN payment_reversal_conflict_resolution r ON r.id = d.resolution_id
                JOIN payment_void_attempt a ON a.id = d.void_attempt_id WHERE r.public_id = ? AND a.public_id = ?
                """, String.class, resolution, replacement.attemptId())).isEqualTo(replacementClaimed ? "VERIFIED_PROVIDER" : "NOT_DISPATCHED");
        assertThat(jdbc.queryForObject("""
                SELECT SUM(effect.amount) FROM payment_reversal_component_effect effect
                JOIN payment_void_operation o ON o.id = effect.void_operation_id WHERE o.public_id = ?
                """, BigDecimal.class, first.operationId())).isEqualByComparingTo(first.view().amount());
        assertThat(voids.execute(replacement).status()).isEqualTo("SUCCEEDED");
        assertThat(voidProvider.calls()).isEqualTo(calls);
        if (replacementClaimed) {
            voidResults.recordRefund(orderId, returnId, replacement.operationId(), replacement.attemptId(),
                    new VoidProvider.Result(VoidProvider.Outcome.DEFINITIVE_FAILED, "replacement-repeat", "00", "09", null, "d".repeat(64)));
            assertThat(refundConflicts(replacement.attemptId())).isZero();
        }
    }

    @Test
    void conflictResolutionKeepsSettledReturnFencedWhenCorrectionWouldMakeItUnderpaid() {
        var fixture = inspectedRefund("res-underpaid");
        var reversal = fixture.reversal();
        UUID orderId = fixture.flow().orderId(), returnId = fixture.returnId();
        assertThat(voidResults.claimRefund(orderId, returnId, reversal.operationId(), reversal.attemptId())).isNotNull();
        String number = Long.toUnsignedString(UUID.randomUUID().getLeastSignificantBits());
        voidResults.recordRefund(orderId, returnId, reversal.operationId(), reversal.attemptId(),
                new VoidProvider.Result(VoidProvider.Outcome.SUCCEEDED, "settled", "00", "00", number, "e".repeat(64)));
        voidResults.applyRefund(orderId, returnId, reversal.operationId(), reversal.attemptId());
        String failure = "f".repeat(64);
        voidResults.recordRefund(orderId, returnId, reversal.operationId(), reversal.attemptId(),
                new VoidProvider.Result(VoidProvider.Outcome.DEFINITIVE_FAILED, "later-failed", "00", "09", number, failure));
        assertThatThrownBy(() -> conflictResolutions.resolve(fixture.flow().operations(), orderId, "resolution-negative",
                Map.of(reversal.attemptId(), failure))).isInstanceOfSatisfying(BusinessConflictException.class,
                        error -> assertThat(error.code()).isEqualTo("REVERSAL_RESOLUTION_INCOMPLETE"));
        assertThat(jdbc.queryForObject("SELECT status FROM fulfillment_return_request WHERE public_id = ?", String.class, returnId))
                .isEqualTo("CLOSED");
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM payment_refund_evidence_conflict WHERE void_attempt_public_id = ? AND resolved_at IS NULL
                """, Integer.class, reversal.attemptId())).isOne();
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM payment_reversal_settlement_correction c
                JOIN payment_void_attempt a ON a.id = c.void_attempt_id WHERE a.public_id = ?
                """, Integer.class, reversal.attemptId())).isZero();
    }

    @Test
    void conflictResolutionRejectsDoubleSettlementThenAppliesBalancedSignedCorrections() {
        var fixture = inspectedRefund("res-balanced");
        var first = fixture.reversal();
        var actor = fixture.flow().operations();
        UUID orderId = fixture.flow().orderId(), returnId = fixture.returnId();
        var dispatch = voidResults.claimRefund(orderId, returnId, first.operationId(), first.attemptId());
        clock.set(clock.instant().plusSeconds(120));
        refundReconciliation.reconcile(orderId, returnId, first.operationId(), first.attemptId(), actor, "first-failed",
                settlementEvidence(dispatch, RefundReconciliationService.Outcome.DEFINITIVE_FAILED, "provider-failure", "a".repeat(64)));
        var replacement = returns.reserveRefundRetry(actor, orderId, returnId, "replacement");
        assertThat(voidResults.claimRefund(orderId, returnId, replacement.operationId(), replacement.attemptId())).isNotNull();
        String firstNumber = Long.toUnsignedString(UUID.randomUUID().getLeastSignificantBits());
        String secondNumber = Long.toUnsignedString(UUID.randomUUID().getLeastSignificantBits());
        String firstSuccess = "b".repeat(64), secondSuccess = "c".repeat(64), secondFailure = "d".repeat(64);
        voidResults.recordRefund(orderId, returnId, replacement.operationId(), replacement.attemptId(),
                new VoidProvider.Result(VoidProvider.Outcome.SUCCEEDED, "second-settled", "00", "00", secondNumber, secondSuccess));
        voidResults.applyRefund(orderId, returnId, replacement.operationId(), replacement.attemptId());
        voidResults.recordRefund(orderId, returnId, first.operationId(), first.attemptId(),
                new VoidProvider.Result(VoidProvider.Outcome.SUCCEEDED, "first-settled", "00", "00", firstNumber, firstSuccess));
        assertThatThrownBy(() -> conflictResolutions.resolve(actor, orderId, "double-settlement",
                Map.of(first.attemptId(), firstSuccess, replacement.attemptId(), secondSuccess)))
                .isInstanceOfSatisfying(BusinessConflictException.class,
                        error -> assertThat(error.code()).isEqualTo("REVERSAL_RESOLUTION_INCOMPLETE"));
        voidResults.recordRefund(orderId, returnId, replacement.operationId(), replacement.attemptId(),
                new VoidProvider.Result(VoidProvider.Outcome.DEFINITIVE_FAILED, "second-rejected", "00", "09", secondNumber, secondFailure));
        UUID resolution = conflictResolutions.resolve(actor, orderId, "double-settlement",
                Map.of(first.attemptId(), firstSuccess, replacement.attemptId(), secondFailure));
        assertThat(jdbc.queryForList("""
                SELECT c.delta_sign FROM payment_reversal_settlement_correction c
                JOIN payment_reversal_conflict_resolution r ON r.id = c.resolution_id WHERE r.public_id = ?
                """, Integer.class, resolution)).containsExactlyInAnyOrder(1, -1);
        assertThat(jdbc.queryForObject("""
                SELECT SUM(effect.amount) FROM payment_reversal_component_effect effect
                JOIN payment_void_operation o ON o.id = effect.void_operation_id WHERE o.public_id = ?
                """, BigDecimal.class, first.operationId())).isEqualByComparingTo(first.view().amount());
        assertThat(jdbc.queryForObject("SELECT status FROM payment_void_attempt WHERE public_id = ?", String.class,
                replacement.attemptId())).isEqualTo("SUCCEEDED");

        var duplicate = inspectedRefund("res-duplicate");
        var other = duplicate.reversal();
        UUID otherOrder = duplicate.flow().orderId();
        assertThat(voidResults.claimRefund(otherOrder, duplicate.returnId(), other.operationId(), other.attemptId())).isNotNull();
        voidResults.recordRefund(otherOrder, duplicate.returnId(), other.operationId(), other.attemptId(),
                new VoidProvider.Result(VoidProvider.Outcome.SUCCEEDED, "other-reuses-number", "00", "00", firstNumber, "e".repeat(64)));
        assertThat(refundConflicts(other.attemptId())).isOne();
        voidResults.recordRefund(orderId, returnId, first.operationId(), first.attemptId(),
                new VoidProvider.Result(VoidProvider.Outcome.SUCCEEDED, "original-repeats", "00", "00", firstNumber, "f".repeat(64)));
        assertThat(refundConflicts(first.attemptId())).isOne();
    }

    @Test
    void resolvesPaymentOnlyEvidenceAfterProviderReplyEstablishesAttemptIdentity() throws Exception {
        var fixture = inspectedRefund("res-bind-later");
        var reversal = fixture.reversal();
        var actor = fixture.flow().operations();
        UUID orderId = fixture.flow().orderId(), returnId = fixture.returnId();
        var dispatch = voidResults.claimRefund(orderId, returnId, reversal.operationId(), reversal.attemptId());
        voidResults.recordRefund(orderId, returnId, reversal.operationId(), reversal.attemptId(),
                new VoidProvider.Result(VoidProvider.Outcome.UNKNOWN, null, null, null, null, null));
        assertThat(voidResults.applyRefund(orderId, returnId, reversal.operationId(), reversal.attemptId()).status()).isEqualTo("UNKNOWN");
        String number = Long.toUnsignedString(UUID.randomUUID().getLeastSignificantBits());
        String body = signedDetachedRefund(dispatch.originalMerchantReference(), dispatch.reversalType(), dispatch.amountVnd(), number, "00");
        var operator = loggedIn(actor);
        var customer = loggedIn(fixture.flow().customer());
        String reviewPath = "/api/v1/operations/fulfillments/" + orderId + "/reversal-review";
        String signed = json.writeValueAsString(Map.of("signedResponse", body));
        assertThat(getAs(customer, reviewPath).statusCode()).isEqualTo(403);
        assertThat(postReturn(customer, reviewPath + "/evidence", null, signed).statusCode()).isEqualTo(403);
        var observed = postReturn(operator, reviewPath + "/evidence", null, signed);
        assertThat(observed.statusCode()).isEqualTo(200);
        assertThat(json.readTree(observed.body()).path("disposition").asString()).isEqualTo("REVIEW_REQUIRED");
        String hash = jdbc.queryForObject("""
                SELECT v.evidence_hash FROM payment_verified_refund_evidence v JOIN payment p ON p.id = v.payment_id
                JOIN commerce_order o ON o.id = p.order_id WHERE o.public_id = ? AND v.void_attempt_public_id IS NULL
                """, String.class, orderId);
        var selection = Map.of(reversal.attemptId(), hash);
        String resolve = json.writeValueAsString(Map.of("evidenceByAttempt", selection));
        var unresolved = postReturn(operator, reviewPath + "/resolve", "bind-provider", resolve);
        assertThat(unresolved.statusCode()).isEqualTo(409);
        assertThat(json.readTree(unresolved.body()).path("code").asString()).isEqualTo("REVERSAL_RESOLUTION_INCOMPLETE");
        voidResults.recordRefund(orderId, returnId, reversal.operationId(), reversal.attemptId(),
                new VoidProvider.Result(VoidProvider.Outcome.SUCCEEDED, "outbound-reply", "00", "00", number, hash));
        assertThat(voidResults.applyRefund(orderId, returnId, reversal.operationId(), reversal.attemptId()).status()).isEqualTo("UNKNOWN");
        var review = getAs(operator, reviewPath);
        assertThat(review.statusCode()).isEqualTo(200);
        assertThat(json.readTree(review.body()).path("evidence").toString()).contains(hash, reversal.attemptId().toString());
        var resolved = postReturn(operator, reviewPath + "/resolve", "bind-provider", resolve);
        assertThat(resolved.statusCode()).isEqualTo(200);
        assertThat(json.readTree(resolved.body()).path("resolutionId").asString()).isNotBlank();
        assertThat(voids.execute(reversal).status()).isEqualTo("SUCCEEDED");
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM payment_refund_evidence_conflict f JOIN payment p ON p.id = f.payment_id
                JOIN commerce_order o ON o.id = p.order_id WHERE o.public_id = ? AND f.resolved_at IS NULL
                """, Integer.class, orderId)).isZero();
    }

    @Test
    void detachedEvidenceCorrelatesKnownReversalAndFencesUnknownEqualAmount() {
        var cart = roundedReturnFixture("detach-ref", 2, 200_000, false);
        var actor = cart.operations();
        UUID orderId = cart.facts().orderId();
        UUID returnId = receivedRefundReturn(cart, cart.facts().items().getFirst(), 1, "detached-partial");
        returns.inspectRefundReturn(actor, orderId, returnId, "inspect-detached",
                List.of(new ReturnRequestService.InspectionLine(returnItemId(returnId), 0, 0, 1)));
        var reversal = returns.reserveRefund(actor, orderId, returnId, "reserve-detached");
        var first = voidResults.claimRefund(orderId, returnId, reversal.operationId(), reversal.attemptId());
        String knownNumber = Long.toUnsignedString(UUID.randomUUID().getLeastSignificantBits());
        voidResults.recordRefund(orderId, returnId, reversal.operationId(), reversal.attemptId(),
                new VoidProvider.Result(VoidProvider.Outcome.DEFINITIVE_FAILED, "first", "00", "09", knownNumber, "a".repeat(64)));
        voidResults.applyRefund(orderId, returnId, reversal.operationId(), reversal.attemptId());
        var retry = returns.reserveRefundRetry(actor, orderId, returnId, "detached-retry");
        var second = voidResults.claimRefund(orderId, returnId, retry.operationId(), retry.attemptId());
        assertThat(second.amountVnd()).isEqualTo(first.amountVnd());
        assertThat(first.reversalType()).isEqualTo(VoidProvider.ReversalType.PARTIAL);
        assertThat(second.reversalType()).isEqualTo(first.reversalType());
        assertThat(second.requestReference()).isNotEqualTo(first.requestReference());
        String secondNumber = Long.toUnsignedString(UUID.randomUUID().getLeastSignificantBits());
        voidResults.recordRefund(orderId, returnId, retry.operationId(), retry.attemptId(),
                new VoidProvider.Result(VoidProvider.Outcome.UNKNOWN, "second", "00", "05", secondNumber, "e".repeat(64)));
        assertThat(voidResults.applyRefund(orderId, returnId, retry.operationId(), retry.attemptId()).status()).isEqualTo("UNKNOWN");

        String agrees = signedDetachedRefund(first.originalMerchantReference(), first.reversalType(), first.amountVnd(), knownNumber, "09");
        assertThatThrownBy(() -> detachedRefunds.observe(cart.customer(), agrees))
                .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
        assertThat(detachedRefunds.observe(actor, signedDetachedRefund("missing-capture", first.reversalType(), first.amountVnd(), knownNumber, "09")))
                .isEqualTo(DetachedRefundEvidenceService.Disposition.UNCORRELATED);
        assertThat(detachedRefunds.observe(actor, agrees)).isEqualTo(DetachedRefundEvidenceService.Disposition.MATCHED);
        assertThat(refundConflicts(reversal.attemptId())).isZero();

        String contrary = signedDetachedRefund(first.originalMerchantReference(), first.reversalType(), first.amountVnd(), knownNumber, "00");
        assertThat(detachedRefunds.observe(actor, contrary)).isEqualTo(DetachedRefundEvidenceService.Disposition.REVIEW_REQUIRED);
        assertThat(detachedRefunds.observe(actor, contrary)).isEqualTo(DetachedRefundEvidenceService.Disposition.REVIEW_REQUIRED);
        assertThat(refundConflicts(reversal.attemptId())).isOne();
        assertThat(refundConflicts(retry.attemptId())).isZero();

        String authenticatedSecond = signedDetachedRefund(second.originalMerchantReference(), second.reversalType(), second.amountVnd(), secondNumber, "00");
        assertThat(detachedRefunds.observe(actor, authenticatedSecond)).isEqualTo(DetachedRefundEvidenceService.Disposition.REVIEW_REQUIRED);
        assertThat(refundConflicts(reversal.attemptId())).isOne();
        assertThat(refundConflicts(retry.attemptId())).isOne();

        String unknown = signedDetachedRefund(first.originalMerchantReference(), second.reversalType(), second.amountVnd(), "9287512", "00");
        assertThat(detachedRefunds.observe(actor, unknown)).isEqualTo(DetachedRefundEvidenceService.Disposition.REVIEW_REQUIRED);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM payment_refund_evidence_conflict f JOIN payment p ON p.id = f.payment_id
                JOIN commerce_order o ON o.id = p.order_id WHERE o.public_id = ? AND f.void_attempt_public_id IS NULL
                """, Integer.class, orderId)).isOne();
        assertThat(jdbc.queryForObject("SELECT status FROM payment_void_attempt WHERE public_id = ?", String.class,
                retry.attemptId())).isEqualTo("UNKNOWN");
    }

    @Test
    void detachedEvidenceRecognizesExistingFullVoid() {
        Flow flow = paidFlow("detached-void", 1);
        var cancelled = cancellations.cancel(flow.customer(), flow.orderId(), "detached-void-cancel").financialVoid();
        assertThat(cancelled.status()).isEqualTo("SUCCEEDED");
        String number = jdbc.queryForObject("SELECT provider_transaction_no FROM payment_void_attempt WHERE public_id = ?",
                String.class, cancelled.attemptId());
        String evidence = signedDetachedRefund(flow.attempt().merchantTransactionReference(), VoidProvider.ReversalType.FULL,
                cancelled.amount().longValueExact(), number, "00");
        assertThat(detachedRefunds.observe(flow.operations(), evidence)).isEqualTo(DetachedRefundEvidenceService.Disposition.MATCHED);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM payment_refund_evidence_conflict f JOIN payment p ON p.id = f.payment_id
                JOIN commerce_order o ON o.id = p.order_id WHERE o.public_id = ?
                """, Integer.class, flow.orderId())).isZero();
    }

    private static String signedDetachedRefund(String capture, VoidProvider.ReversalType type, long amount, String reversal, String status) {
        var fields = new LinkedHashMap<String, String>();
        fields.put("vnp_ResponseId", "DETACHED" + shortId());
        fields.put("vnp_Command", "refund");
        fields.put("vnp_ResponseCode", "00");
        fields.put("vnp_Message", "Refund status");
        fields.put("vnp_TmnCode", "TESTTMNCODE");
        fields.put("vnp_TxnRef", capture);
        fields.put("vnp_Amount", Long.toString(amount * 100));
        fields.put("vnp_BankCode", "");
        fields.put("vnp_PayDate", "");
        fields.put("vnp_TransactionNo", reversal);
        fields.put("vnp_TransactionType", type.vnpCode());
        fields.put("vnp_TransactionStatus", status);
        fields.put("vnp_OrderInfo", "Refund " + capture);
        fields.put("vnp_SecureHash", new VnPayCrypto(HASH_SECRET).hmac(VnPayVoidProvider.responseChecksum(fields)));
        return tools.jackson.databind.json.JsonMapper.builder().build().writeValueAsString(fields);
    }

    @Test
    void manualDefinitiveFailureReleasesOnlyMatchingRefundCapacity() {
        var fixture = inspectedRefund("ref-man-f");
        var reversal = fixture.reversal();
        UUID orderId = fixture.flow().orderId(), returnId = fixture.returnId();
        var dispatch = voidResults.claimRefund(orderId, returnId, reversal.operationId(), reversal.attemptId());
        assertThat(dispatch).isNotNull();
        voidResults.recordRefund(orderId, returnId, reversal.operationId(), reversal.attemptId(),
                new VoidProvider.Result(VoidProvider.Outcome.UNKNOWN, null, null, null, null, null));
        assertThat(voidResults.applyRefund(orderId, returnId, reversal.operationId(), reversal.attemptId()).status())
                .isEqualTo("UNKNOWN");
        var wrong = new RefundReconciliationService.Evidence(RefundReconciliationService.Outcome.DEFINITIVE_FAILED,
                "TESTTMNCODE", dispatch.originalMerchantReference(), dispatch.requestReference(), dispatch.reversalType(),
                dispatch.amountVnd() + 1, "merchant-statement-5", "f".repeat(64));
        assertThatThrownBy(() -> refundReconciliation.reconcile(orderId, returnId, reversal.operationId(), reversal.attemptId(),
                fixture.flow().operations(), "manual-failed", wrong))
                .isInstanceOfSatisfying(BusinessConflictException.class,
                        error -> assertThat(error.code()).isEqualTo("REFUND_EVIDENCE_MISMATCH"));
        assertThat(voids.execute(reversal).allocationStatuses()).containsExactly("ACTIVE");

        var evidence = settlementEvidence(dispatch, RefundReconciliationService.Outcome.DEFINITIVE_FAILED,
                "merchant-statement-5", "f".repeat(64));
        assertThat(refundReconciliation.reconcile(orderId, returnId, reversal.operationId(), reversal.attemptId(),
                fixture.flow().operations(), "manual-failed", evidence).outcome())
                .isEqualTo(RefundReconciliationService.Outcome.DEFINITIVE_FAILED);
        assertThat(voids.execute(reversal).allocationStatuses()).containsExactly("RELEASED");
        assertThat(returns.reserveRefundRetry(fixture.flow().operations(), orderId, returnId, "manual-failed-retry")
                .view().generation()).isEqualTo(2);
    }

    private static RefundReconciliationService.Evidence settlementEvidence(VoidProvider.Request dispatch,
            RefundReconciliationService.Outcome outcome, String settlementReference, String digest) {
        return new RefundReconciliationService.Evidence(outcome, "TESTTMNCODE", dispatch.originalMerchantReference(),
                dispatch.requestReference(), dispatch.reversalType(), dispatch.amountVnd(), settlementReference, digest);
    }

    private InspectedRefund inspectedRefund(String name) {
        var flow = paidFlow(name, 1);
        var pickup = fulfillments.create(flow.operations(), flow.orderId());
        fulfillments.startPicking(flow.operations(), pickup.id());
        fulfillments.prepare(flow.operations(), pickup.id());
        fulfillments.handover(flow.operations(), pickup.id(), name + "-handover");
        var facts = transactions.execute(status -> orderRepository.findLockedByPublicId(flow.orderId())
                .orElseThrow().paymentFacts());
        var cart = new CartFlow(flow.customer(), flow.operations(), facts, flow.attempt());
        UUID returnId = receivedRefundReturn(cart, facts.items().getFirst(), 1, name);
        returns.inspectRefundReturn(flow.operations(), flow.orderId(), returnId, name + "-inspect",
                List.of(new ReturnRequestService.InspectionLine(returnItemId(returnId), 0, 0, 1)));
        return new InspectedRefund(flow, returnId, returns.reserveRefund(flow.operations(), flow.orderId(), returnId, name + "-reserve"));
    }

    private record InspectedRefund(Flow flow, UUID returnId, VoidService.Reservation reversal) { }

    @Test
    void undispatchedRefundRecoveryRejectsUnprovenAttemptsAndAllowsRetry() {
        var fixture = inspectedRefund("ref-notsent");
        var reversal = fixture.reversal();
        UUID orderId = fixture.flow().orderId(), returnId = fixture.returnId();
        var actor = fixture.flow().operations();
        int providerCalls = voidProvider.calls();
        assertThatThrownBy(() -> refundReconciliation.cancelUndispatched(orderId, returnId, reversal.operationId(),
                reversal.attemptId(), actor, "not-sent")).isInstanceOfSatisfying(BusinessConflictException.class,
                        error -> assertThat(error.code()).isEqualTo("REFUND_RECONCILE_TOO_EARLY"));
        clock.set(clock.instant().plusSeconds(120));
        jdbc.update("UPDATE payment_void_attempt SET dispatch_protocol = 0 WHERE public_id = ?", reversal.attemptId());
        assertThatThrownBy(() -> refundReconciliation.cancelUndispatched(orderId, returnId, reversal.operationId(),
                reversal.attemptId(), actor, "not-sent")).isInstanceOfSatisfying(BusinessConflictException.class,
                        error -> assertThat(error.code()).isEqualTo("REFUND_DISPATCH_UNCERTAIN"));
        assertThat(voids.execute(reversal).allocationStatuses()).containsExactly("ACTIVE");
        jdbc.update("UPDATE payment_void_attempt SET dispatch_protocol = 1, dispatch_merchant_code = 'TESTTMNCODE' WHERE public_id = ?",
                reversal.attemptId());
        assertThatThrownBy(() -> refundReconciliation.cancelUndispatched(orderId, returnId, reversal.operationId(),
                reversal.attemptId(), actor, "not-sent")).isInstanceOfSatisfying(BusinessConflictException.class,
                        error -> assertThat(error.code()).isEqualTo("REFUND_DISPATCH_UNCERTAIN"));
        assertThat(voids.execute(reversal).allocationStatuses()).containsExactly("ACTIVE");
        jdbc.update("UPDATE payment_void_attempt SET dispatch_merchant_code = NULL WHERE public_id = ?", reversal.attemptId());
        var result = refundReconciliation.cancelUndispatched(orderId, returnId, reversal.operationId(), reversal.attemptId(),
                actor, "not-sent");
        assertThat(result.source()).isEqualTo(RefundReconciliationService.Source.NOT_DISPATCHED);
        assertThat(refundReconciliation.cancelUndispatched(orderId, returnId, reversal.operationId(), reversal.attemptId(),
                actor, "not-sent")).isEqualTo(result);
        assertThat(voids.execute(reversal).allocationStatuses()).containsExactly("RELEASED");
        assertThat(voidProvider.calls()).isEqualTo(providerCalls);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM payment_refund_reconciliation_command WHERE void_attempt_public_id = ?
                    AND resolution_source = 'NOT_DISPATCHED' AND settlement_reference IS NULL AND evidence_hash IS NULL
                """, Integer.class, reversal.attemptId())).isOne();
        var retry = returns.reserveRefundRetry(actor, orderId, returnId, "after-not-sent");
        assertThat(retry.view().generation()).isEqualTo(2);
        assertThat(voidResults.claimRefund(orderId, returnId, reversal.operationId(), reversal.attemptId())).isNull();
        assertThat(voidResults.claimRefund(orderId, returnId, retry.operationId(), retry.attemptId())).isNotNull();
        assertThatThrownBy(() -> refundReconciliation.cancelUndispatched(orderId, returnId, retry.operationId(),
                retry.attemptId(), actor, "not-sent-retry")).isInstanceOfSatisfying(BusinessConflictException.class,
                        error -> assertThat(error.code()).isEqualTo("REFUND_DISPATCH_UNCERTAIN"));
    }

    @Test
    void recoveryAndDispatchClaimCannotBothWinOnSameRefundAttempt() throws Exception {
        var fixture = inspectedRefund("ref-claim-race");
        var reversal = fixture.reversal();
        UUID orderId = fixture.flow().orderId(), returnId = fixture.returnId();
        clock.set(clock.instant().plusSeconds(120));
        try (var executor = Executors.newFixedThreadPool(2)) {
            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch start = new CountDownLatch(1);
            var claim = executor.submit(() -> race(ready, start,
                    () -> voidResults.claimRefund(orderId, returnId, reversal.operationId(), reversal.attemptId())));
            var recover = executor.submit(() -> race(ready, start, () -> refundReconciliation.cancelUndispatched(
                    orderId, returnId, reversal.operationId(), reversal.attemptId(), fixture.flow().operations(), "race")));
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            Object claimed = claim.get(15, TimeUnit.SECONDS);
            Object recovered = recover.get(15, TimeUnit.SECONDS);
            if (claimed != null) {
                assertThat(claimed).isInstanceOf(VoidProvider.Request.class);
                assertThat(recovered).isInstanceOfSatisfying(BusinessConflictException.class,
                        error -> assertThat(error.code()).isEqualTo("REFUND_DISPATCH_UNCERTAIN"));
            } else {
                assertThat(recovered).isInstanceOfSatisfying(RefundReconciliationService.Resolution.class,
                        result -> assertThat(result.source()).isEqualTo(RefundReconciliationService.Source.NOT_DISPATCHED));
            }
        }
    }

    @Test
    void reversalReportsShareStaleAndConflictExceptionsWithoutChangingNetSales() {
        var fixture = inspectedRefund("ref-report");
        var flow = fixture.flow();
        var reversal = fixture.reversal();
        var actor = flow.operations();
        UUID location = flow.locationId();
        Instant created = clock.instant();
        LocalDate day = created.atZone(ZoneId.of("Asia/Ho_Chi_Minh")).toLocalDate();
        clock.set(created.plusSeconds(119));
        assertThat(reports.netSales(actor, day, day.plusDays(1), location).exceptionCount()).isZero();
        assertThat(reports.reconciliation(actor, day, day.plusDays(1), location, 0, 1, true).entries()).isEmpty();

        clock.set(created.plusSeconds(120));
        var stale = reports.reconciliation(actor, day, day.plusDays(1), location, 0, 1, true);
        var staleNet = reports.netSales(actor, day, day.plusDays(1), location);
        assertThat(stale.exceptionAmount()).isEqualTo(staleNet.exceptionAmount()).isEqualTo("125000");
        assertThat(stale.exceptionCount()).isEqualTo(staleNet.exceptionCount()).isOne();
        assertThat(stale.entries()).singleElement().satisfies(row -> {
            assertThat(row.category()).isEqualTo("REFUND_RECONCILIATION");
            assertThat(row.occurredAt()).isEqualTo(created);
            assertThat(row.netEffect()).isEqualTo("0");
        });

        assertThat(voids.execute(reversal).status()).isEqualTo("SUCCEEDED");
        assertThat(reports.reconciliation(actor, day, day.plusDays(1), location).entries())
                .anySatisfy(row -> {
                    assertThat(row.category()).isEqualTo("REFUND");
                    assertThat(row.netEffect()).isEqualTo("-125000");
                });
        clock.set(created.plusSeconds(86_400));
        LocalDate observedDay = day.plusDays(1);
        voidResults.recordRefund(flow.orderId(), fixture.returnId(), reversal.operationId(), reversal.attemptId(),
                new VoidProvider.Result(VoidProvider.Outcome.SUCCEEDED, "different-ref", "00", "00", "794206100", "8".repeat(64)));
        jdbc.update("""
                INSERT INTO payment_refund_evidence_conflict(payment_id, evidence_hash, verified_outcome, observed_at)
                SELECT p.id, ?, 'SUCCEEDED', ? FROM payment p JOIN commerce_order o ON o.id = p.order_id
                WHERE o.public_id = ?
                """, "9".repeat(64), LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC), flow.orderId());
        var net = reports.netSales(actor, observedDay, observedDay.plusDays(1), location);
        var first = reports.reconciliation(actor, observedDay, observedDay.plusDays(1), location, 0, 1, true);
        var second = reports.reconciliation(actor, observedDay, observedDay.plusDays(1), location, 1, 1, true);
        assertThat(net.netSales()).isEqualTo("0");
        assertThat(net.successfulVoids()).isEqualTo("0");
        assertThat(first.exceptionAmount()).isEqualTo(second.exceptionAmount()).isEqualTo(net.exceptionAmount()).isEqualTo("250000");
        assertThat(first.exceptionCount()).isEqualTo(second.exceptionCount()).isEqualTo(net.exceptionCount()).isEqualTo(2);
        assertThat(first.pagination().hasNext()).isTrue();
        assertThat(second.pagination().hasNext()).isFalse();
        var rows = List.of(first.entries().getFirst(), second.entries().getFirst());
        assertThat(rows).extracting(row -> row.referenceId()).doesNotHaveDuplicates();
        assertThat(rows).allSatisfy(row -> {
            assertThat(row.category()).isEqualTo("REVERSAL_EVIDENCE_CONFLICT");
            assertThat(row.amount()).isEqualTo("125000");
            assertThat(row.netEffect()).isEqualTo("0");
            assertThat(row.occurredAt()).isEqualTo(clock.instant());
        });
        assertThat(reports.netSales(actor, day, day.plusDays(1), location).exceptionCount()).isZero();
        var other = pending("report-other", 1);
        assertThat(reports.netSales(other.operations(), observedDay, observedDay.plusDays(1), other.locationId()).exceptionCount()).isZero();
        assertThat(reports.reconciliation(other.operations(), observedDay, observedDay.plusDays(1),
                other.locationId(), 0, 1, true).entries()).isEmpty();

        jdbc.update("""
                UPDATE payment_refund_evidence_conflict SET resolved_at = ?, resolved_by = ? WHERE evidence_hash = ?
                """, LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC), actor.publicId(), "9".repeat(64));
        assertThat(reports.netSales(actor, observedDay, observedDay.plusDays(1), location).exceptionCount()).isOne();
        assertThat(reports.reconciliation(actor, observedDay, observedDay.plusDays(1), location).exceptionCount()).isOne();
    }

    @Test
    void signedCorrectionProjectionMovesCapacityAndNetSalesOnItsOwnDate() {
        var refund = inspectedRefund("ref-sign");
        var flow = refund.flow();
        var reversal = refund.reversal();
        voidProvider.next(VoidProvider.Outcome.DEFINITIVE_FAILED);
        assertThat(voids.execute(reversal).status()).isEqualTo("FAILED_RETRYABLE");
        UUID paymentId = jdbc.queryForObject("""
                SELECT p.public_id FROM payment p JOIN commerce_order o ON o.id = p.order_id WHERE o.public_id = ?
                """, UUID.class, flow.orderId());
        UUID itemId = jdbc.queryForObject("""
                SELECT i.public_id FROM commerce_order_item i JOIN commerce_order o ON o.id = i.order_id WHERE o.public_id = ?
                """, UUID.class, flow.orderId());
        Instant base = clock.instant();
        LocalDate originalDay = base.atZone(ZoneId.of("Asia/Ho_Chi_Minh")).toLocalDate();
        assertThat(voidAllocations.usedPaymentCapacity(paymentId)).isEqualByComparingTo("0");

        clock.set(base.plusSeconds(86_400));
        UUID positive = seedSettlementCorrection(flow.operations(), reversal.operationId(), reversal.attemptId(), 1, "positive");
        assertThat(voidAllocations.usedPaymentCapacity(paymentId)).isEqualByComparingTo("125000");
        assertThat(voidAllocations.usedCapacity("ORDER_ITEM", itemId)).isEqualByComparingTo("125000");
        assertCorrectionInReports(flow, positive, originalDay.plusDays(1), "125000", "-125000");

        clock.set(base.plusSeconds(172_800));
        UUID negative = seedSettlementCorrection(flow.operations(), reversal.operationId(), reversal.attemptId(), -1, "negative");
        assertThat(voidAllocations.usedPaymentCapacity(paymentId)).isEqualByComparingTo("0");
        assertThat(voidAllocations.usedCapacity("ORDER_ITEM", itemId)).isEqualByComparingTo("0");
        assertCorrectionInReports(flow, negative, originalDay.plusDays(2), "-125000", "125000");
        assertThat(reports.netSales(flow.operations(), originalDay, originalDay.plusDays(1),
                flow.locationId()).successfulVoids()).isEqualTo("0");
        assertThat(voids.execute(reversal).allocationStatuses()).containsExactly("RELEASED");
    }

    @Test
    void multiComponentCorrectionsKeepOneStableReportRowPerCommand() {
        var cart = deliveryCartFlow("cor-multi", 2);
        results.apply(cartSuccess(cart));
        voidProvider.next(VoidProvider.Outcome.DEFINITIVE_FAILED);
        var cancellation = cancellations.cancel(cart.customer(), cart.facts().orderId(), "projection-cancel").financialVoid();
        assertThat(cancellation.status()).isEqualTo("FAILED_RETRYABLE");
        clock.set(clock.instant().plusSeconds(86_400));
        var day = clock.instant().atZone(ZoneId.of("Asia/Ho_Chi_Minh")).toLocalDate();
        UUID plus = seedSettlementCorrection(cart.operations(), cancellation.id(), cancellation.attemptId(), 1, "group-plus");
        UUID minus = seedSettlementCorrection(cart.operations(), cancellation.id(), cancellation.attemptId(), -1, "group-minus");
        UUID location = cart.facts().locationId();
        var first = reports.reconciliation(cart.operations(), day, day.plusDays(1), location, 0, 1);
        var second = reports.reconciliation(cart.operations(), day, day.plusDays(1), location, 1, 1);
        assertThat(first.pagination().hasNext()).isTrue();
        assertThat(second.pagination().hasNext()).isFalse();
        var rows = List.of(first.entries().getFirst(), second.entries().getFirst());
        assertThat(rows).extracting(row -> row.referenceId()).containsExactlyInAnyOrder(plus, minus);
        String total = Long.toString(cart.facts().totalAmount());
        assertThat(rows).extracting(row -> row.amount()).containsExactlyInAnyOrder(total, "-" + total);
        assertThat(rows).allSatisfy(row -> assertThat(row.category()).isEqualTo("REVERSAL_CORRECTION"));
    }

    private UUID seedSettlementCorrection(SessionPrincipal actor, UUID operationId, UUID attemptId, int sign, String key) {
        UUID commandId = UUID.randomUUID();
        UUID correctionId = UUID.randomUUID();
        // Projection fixture. A later application service will own creation and validate the complete affected set.
        assertThat(jdbc.update("""
                INSERT INTO payment_reversal_conflict_resolution
                    (public_id, payment_id, actor_account_public_id, idempotency_key, request_fingerprint, committed_at)
                SELECT ?, op.payment_id, ?, ?, ?, ? FROM payment_void_operation op WHERE op.public_id = ?
                """, commandId, actor.publicId(), key, "a".repeat(64),
                LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC), operationId)).isOne();
        assertThat(jdbc.update("""
                INSERT INTO payment_reversal_settlement_correction
                    (public_id, resolution_id, void_attempt_id, delta_sign, settlement_reference, evidence_hash)
                SELECT ?, c.id, a.id, ?, ?, ? FROM payment_reversal_conflict_resolution c
                CROSS JOIN payment_void_attempt a WHERE c.public_id = ? AND a.public_id = ?
                """, correctionId, sign, "fixture-" + key, "b".repeat(64), commandId, attemptId)).isOne();
        return correctionId;
    }

    private void assertCorrectionInReports(Flow flow, UUID correctionId, LocalDate day, String reversalAmount, String netEffect) {
        var net = reports.netSales(flow.operations(), day, day.plusDays(1), flow.locationId());
        assertThat(net.successfulVoids()).isEqualTo(reversalAmount);
        assertThat(net.netSales()).isEqualTo(netEffect);
        var sales = reports.productSales(flow.operations(), day, day.plusDays(1), flow.locationId());
        assertThat(sales.successfulVoids()).isEqualTo(reversalAmount);
        assertThat(sales.netSales()).isEqualTo(netEffect);
        assertThat(reports.reconciliation(flow.operations(), day, day.plusDays(1), flow.locationId()).entries())
                .singleElement().satisfies(row -> {
                    assertThat(row.referenceId()).isEqualTo(correctionId);
                    assertThat(row.category()).isEqualTo("REVERSAL_CORRECTION");
                    assertThat(row.amount()).isEqualTo(reversalAmount);
                    assertThat(row.netEffect()).isEqualTo(netEffect);
                    assertThat(row.exception()).isFalse();
                });
    }

    @Test
    void exchangeApprovalRevalidatesPriceAndExpiresOldHoldBeforeReserving() throws Exception {
        var exchange = exchangeFixture("exchange", 1);
        var cart = exchange.cart();
        UUID orderId = cart.facts().orderId();
        UUID locationId = cart.facts().locationId();
        var actor = cart.operations();
        var original = exchange.original();
        UUID target = exchange.target();
        var request = exchange.request(1);
        UUID first = returns.create(cart.customer(), orderId, "exchange-first", request).returnId();
        UUID second = returns.create(cart.customer(), orderId, "exchange-second", request).returnId();
        clock.set(clock.instant().plusSeconds(1));
        catalog.setPrice(actor, target, original.unitPriceAmount() + 1);
        assertThatThrownBy(() -> returns.approveSizeExchange(actor, orderId, first, "approve-first"))
                .isInstanceOfSatisfying(BusinessConflictException.class,
                        error -> assertThat(error.code()).isEqualTo("EXCHANGE_VARIANT_INELIGIBLE"));
        clock.set(clock.instant().plusSeconds(1));
        catalog.setPrice(actor, target, original.unitPriceAmount());
        var approved = returns.approveSizeExchange(actor, orderId, first, "approve-first");
        assertThat(approved.status()).isEqualTo("APPROVED");
        assertThat(returns.approveSizeExchange(actor, orderId, first, "approve-first")).isEqualTo(approved);
        assertThatThrownBy(() -> returns.approveSizeExchange(actor, orderId, second, "approve-second"))
                .isInstanceOfSatisfying(BusinessConflictException.class,
                        error -> assertThat(error.code()).isEqualTo("INSUFFICIENT_INVENTORY"));
        UUID firstHold = exchangeHold(first);
        assertThat(jdbc.queryForObject("SELECT status FROM inventory_reservation WHERE public_id = ?", String.class, firstHold))
                .isEqualTo("EXCHANGE_HELD");
        assertThatThrownBy(() -> reservations.releaseOwn(cart.customer(), firstHold)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> returns.cancel(cart.customer(), orderId, first, "owner-cancel-exchange"))
                .isInstanceOfSatisfying(BusinessConflictException.class,
                        error -> assertThat(error.code()).isEqualTo("RETURN_STATE_CONFLICT"));
        assertThat(returns.cancel(actor, orderId, first, "cancel-exchange").status()).isEqualTo("CANCELLED");
        assertThat(jdbc.queryForObject("SELECT status FROM inventory_reservation WHERE public_id = ?", String.class, firstHold))
                .isEqualTo("RELEASED");
        UUID third = returns.create(cart.customer(), orderId, "exchange-third", request).returnId();
        assertThat(returns.approveSizeExchange(actor, orderId, third, "approve-third").status()).isEqualTo("APPROVED");
        UUID thirdHold = exchangeHold(third);
        Instant expiry = clock.instant().plus(Duration.ofDays(7));
        clock.set(expiry.minusMillis(1));
        try (var executor = Executors.newSingleThreadExecutor()) {
            CountDownLatch afterScan = new CountDownLatch(1);
            CountDownLatch advanceClock = new CountDownLatch(1);
            var tooLate = executor.submit(() -> {
                clock.pauseOnRead(4, afterScan, advanceClock);
                return catchThrowable(() -> returns.receiveSizeExchange(actor, orderId, third, "receive-expired-exchange"));
            });
            try {
                assertThat(afterScan.await(10, TimeUnit.SECONDS)).isTrue();
                clock.set(expiry);
            } finally {
                advanceClock.countDown();
            }
            assertThat(tooLate.get(10, TimeUnit.SECONDS)).isInstanceOfSatisfying(BusinessConflictException.class,
                    error -> assertThat(error.code()).isEqualTo("RETURN_EXPIRED"));
        }
        assertThat(returns.approveSizeExchange(actor, orderId, second, "approve-second").status()).isEqualTo("APPROVED");
        assertThat(jdbc.queryForObject("SELECT status FROM fulfillment_return_request WHERE public_id = ?", String.class, third))
                .isEqualTo("EXPIRED");
        assertThat(jdbc.queryForObject("SELECT status FROM inventory_reservation WHERE public_id = ?", String.class, thirdHold))
                .isEqualTo("EXPIRED");
        assertThatThrownBy(() -> returns.receiveSizeExchange(actor, orderId, third, "receive-expired-exchange"))
                .isInstanceOfSatisfying(BusinessConflictException.class,
                        error -> assertThat(error.code()).isEqualTo("RETURN_EXPIRED"));
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM audit_event a JOIN org_location l ON l.id = a.location_id
                WHERE a.resource_public_id = ? AND a.action = 'EXCHANGE_HOLD_EXPIRED'
                    AND l.public_id = ? AND a.branch_id = l.branch_id
                """, Integer.class, third, locationId)).isOne();
        UUID secondHold = exchangeHold(second);
        assertThat(returns.receiveSizeExchange(actor, orderId, second, "receive-exchange").status()).isEqualTo("RECEIVED");
        clock.set(clock.instant().plus(Duration.ofDays(7)));
        assertThat(returns.receiveSizeExchange(actor, orderId, second, "receive-exchange").status()).isEqualTo("RECEIVED");
        assertThat(jdbc.queryForObject("SELECT status FROM inventory_reservation WHERE public_id = ?", String.class, secondHold))
                .isEqualTo("EXCHANGE_HELD");
        assertThat(jdbc.queryForObject("""
                SELECT b.reserved FROM inventory_balance b JOIN catalog_product_variant v ON v.id = b.variant_id
                JOIN org_location l ON l.id = b.location_id WHERE v.public_id = ? AND l.public_id = ?
                """, Long.class, target, locationId)).isOne();
        assertThatThrownBy(() -> returns.issueSizeExchange(actor, orderId, second, "issue-exchange"))
                .isInstanceOfSatisfying(BusinessConflictException.class,
                        error -> assertThat(error.code()).isEqualTo("EXCHANGE_NOT_ISSUABLE"));
        var line = new ReturnRequestService.InspectionLine(returnItemId(second), 1, 0, 0);
        assertThat(returns.inspectSizeExchange(actor, orderId, second, "inspect-exchange", line).status()).isEqualTo("INSPECTED");
        var issued = returns.issueSizeExchange(actor, orderId, second, "issue-exchange");
        assertThat(issued.status()).isEqualTo("CLOSED");
        assertThat(returns.issueSizeExchange(actor, orderId, second, "issue-exchange")).isEqualTo(issued);
        assertThat(returnEvents(orderId, third)).containsExactlyInAnyOrder("RETURN_REQUESTED", "RETURN_APPROVED", "EXCHANGE_EXPIRED");
        assertThat(returnEvents(orderId, second)).containsExactlyInAnyOrder(
                "RETURN_REQUESTED", "RETURN_APPROVED", "RETURN_RECEIVED", "RETURN_INSPECTED", "EXCHANGE_ISSUED");
        assertThat(returns.inspectSizeExchange(actor, orderId, second, "inspect-exchange", line).status()).isEqualTo("INSPECTED");
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM inventory_stock_movement WHERE return_request_public_id = ?
                  AND ((operation_type = 'RETURN_RESTOCK' AND variant_public_id = ? AND on_hand_delta = 1 AND reserved_delta = 0)
                    OR (operation_type = 'EXCHANGE_ISSUE' AND variant_public_id = ? AND reservation_public_id = ?
                        AND on_hand_delta = -1 AND reserved_delta = -1))
                """, Integer.class, second, original.variantId(), target, secondHold)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT status FROM inventory_reservation WHERE public_id = ?", String.class, secondHold))
                .isEqualTo("CONSUMED");
        assertThatThrownBy(() -> reservations.requireConsumedForFulfillment(secondHold, locationId))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("Reservation not found");
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM inventory_balance b JOIN catalog_product_variant v ON v.id = b.variant_id
                JOIN org_location l ON l.id = b.location_id
                WHERE v.public_id = ? AND l.public_id = ? AND b.on_hand = 0 AND b.reserved = 0
                """, Integer.class, target, locationId)).isOne();
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM payment_void_operation WHERE return_request_public_id = ?
                """, Integer.class, second)).isZero();
        assertThat(orders.readOwn(cart.customer(), orderId).status()).isEqualTo("PAID");
    }

    @Test
    void exchangeInspectionRejectsMixedCustomerDamageAndReleasesOnlyRejectedHold() {
        var exchange = exchangeFixture("dam-exch", 2);
        var cart = exchange.cart();
        var actor = cart.operations();
        UUID orderId = cart.facts().orderId();
        UUID returnId = returns.create(cart.customer(), orderId, "exchange-damage", exchange.request(2)).returnId();
        returns.approveSizeExchange(actor, orderId, returnId, "approve-damage");
        returns.receiveSizeExchange(actor, orderId, returnId, "receive-damage");
        UUID item = returnItemId(returnId);
        assertThatThrownBy(() -> returns.inspectSizeExchange(actor, orderId, returnId, "inspect-damage",
                new ReturnRequestService.InspectionLine(item, 1, 1, 0)))
                .isInstanceOfSatisfying(com.shoecommerce.platform.api.InvalidRequestException.class,
                        error -> assertThat(error.code()).isEqualTo("INVALID_INSPECTION"));
        UUID hold = exchangeHold(returnId);
        assertThat(jdbc.queryForObject("SELECT status FROM inventory_reservation WHERE public_id = ?", String.class, hold))
                .isEqualTo("EXCHANGE_HELD");
        var allDamaged = new ReturnRequestService.InspectionLine(item, 0, 2, 0);
        var rejection = returns.inspectSizeExchange(actor, orderId, returnId, "inspect-damage", allDamaged);
        assertThat(rejection.status()).isEqualTo("CLOSED");
        assertThat(returns.inspectSizeExchange(actor, orderId, returnId, "inspect-damage", allDamaged)).isEqualTo(rejection);
        assertThat(returnEvents(orderId, returnId)).containsExactlyInAnyOrder(
                "RETURN_REQUESTED", "RETURN_APPROVED", "RETURN_RECEIVED", "RETURN_REJECTED");
        assertThat(jdbc.queryForObject("SELECT closure_reason FROM fulfillment_return_request WHERE public_id = ?",
                String.class, returnId)).isEqualTo("REJECTED_DAMAGED");
        assertThat(jdbc.queryForObject("SELECT status FROM inventory_reservation WHERE public_id = ?", String.class, hold))
                .isEqualTo("RELEASED");
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM inventory_balance b JOIN catalog_product_variant v ON v.id = b.variant_id
                JOIN org_location l ON l.id = b.location_id
                WHERE v.public_id = ? AND l.public_id = ? AND b.on_hand = 2 AND b.reserved = 0
                """, Integer.class, exchange.target(), cart.facts().locationId())).isOne();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM inventory_stock_movement WHERE return_request_public_id = ?",
                Integer.class, returnId)).isZero();
        assertThatThrownBy(() -> returns.issueSizeExchange(actor, orderId, returnId, "issue-damage"))
                .isInstanceOfSatisfying(BusinessConflictException.class,
                        error -> assertThat(error.code()).isEqualTo("EXCHANGE_NOT_ISSUABLE"));
    }

    private ExchangeFixture exchangeFixture(String name, long stock) {
        var cart = cartFlow(name, 2);
        results.apply(cartSuccess(cart));
        var actor = cart.operations();
        var pickup = fulfillments.create(actor, cart.facts().orderId());
        fulfillments.startPicking(actor, pickup.id());
        fulfillments.prepare(actor, pickup.id());
        fulfillments.handover(actor, pickup.id(), "handover-" + name);
        var original = cart.facts().items().stream().filter(item -> item.quantity() == 2).findFirst().orElseThrow();
        UUID product = jdbc.queryForObject("""
                SELECT p.public_id FROM catalog_product p JOIN catalog_product_variant v ON v.product_id = p.id
                WHERE v.public_id = ?
                """, UUID.class, original.variantId());
        UUID target = catalog.createVariant(actor, product, "CHANGE-" + shortId(), "45", "Ink");
        catalog.setPrice(actor, target, original.unitPriceAmount());
        adjustments.adjust(actor, target, cart.facts().locationId(), stock, "Exchange test", UUID.randomUUID().toString());
        catalog.publish(actor, target);
        return new ExchangeFixture(cart, original, target);
    }

    private record ExchangeFixture(CartFlow cart, CustomerOrder.ItemFacts original, UUID target) {
        ReturnRequestService.Create request(long quantity) {
            return new ReturnRequestService.Create(ReturnRequestService.Kind.SIZE_EXCHANGE, "Size change",
                    List.of(new ReturnRequestService.Line(original.orderItemId(), quantity, target)));
        }
    }

    @Test
    void overdueExchangeHoldsAreClearedByQuoteAndScopedStockCommands() {
        var quote = exchangeFixture("exp-quote", 1);
        var adjustment = exchangeFixture("exp-adjust", 1);
        var receipt = exchangeFixture("exp-rec", 1);
        var transfer = exchangeFixture("exp-trans", 1);
        UUID quoteReturn = approveExchangeFixture(quote);
        UUID adjustmentReturn = approveExchangeFixture(adjustment);
        UUID receiptReturn = approveExchangeFixture(receipt);
        UUID transferReturn = approveExchangeFixture(transfer);

        var transferCart = transfer.cart();
        UUID branch = transferCart.facts().responsibleBranchId();
        UUID source = transferCart.facts().locationId();
        var admin = bootstrapAdmin();
        UUID destination = scopes.createLocation(admin, branch, "EX-D-" + shortId(), "Exchange transfer destination");
        scopes.setAssignment(admin, transferCart.operations().publicId(), branch, destination, true);
        var transferActor = principal(transferCart.operations().getUsername());
        var draft = transfers.create(transferActor, new InventoryTransferService.CreateCommand(source, destination,
                List.of(new InventoryTransferService.LineCommand(transfer.target(), 1))), "expired-exchange-transfer");
        var unrelated = transfers.create(transferActor, new InventoryTransferService.CreateCommand(source, destination,
                List.of(new InventoryTransferService.LineCommand(transfer.original().variantId(), 1))), "other-sku-transfer");

        clock.set(clock.instant().plus(Duration.ofDays(7)));
        assertThat(pricing.quote(quote.cart().customer(), quote.target()).variantId()).isEqualTo(quote.target());
        assertThat(exchangeStatus(quoteReturn)).isEqualTo("EXPIRED");
        assertThat(exchangeStatus(adjustmentReturn)).isEqualTo("APPROVED");

        var adjusted = adjustments.adjust(adjustment.cart().operations(), adjustment.target(), adjustment.cart().facts().locationId(),
                0, "Expired replacement freed", "expired-exchange-adjust");
        assertThat(adjusted.afterOnHand()).isZero();
        assertThat(exchangeStatus(adjustmentReturn)).isEqualTo("EXPIRED");
        assertThat(exchangeStatus(receiptReturn)).isEqualTo("APPROVED");

        var received = receipts.receive(receipt.cart().operations(), receipt.target(), receipt.cart().facts().locationId(),
                1, null, "expired-exchange-receipt");
        assertThat(received.reserved()).isZero();
        assertThat(exchangeStatus(receiptReturn)).isEqualTo("EXPIRED");
        assertThat(exchangeStatus(transferReturn)).isEqualTo("APPROVED");

        assertThat(transfers.dispatch(transferActor, unrelated.transferId(), "other-sku-dispatch").status())
                .isEqualTo("DISPATCHED");
        assertThat(exchangeStatus(transferReturn)).isEqualTo("APPROVED");
        assertThat(transfers.dispatch(transferActor, draft.transferId(), "expired-exchange-dispatch").status())
                .isEqualTo("DISPATCHED");
        assertThat(exchangeStatus(transferReturn)).isEqualTo("EXPIRED");
    }

    private UUID approveExchangeFixture(ExchangeFixture fixture) {
        var cart = fixture.cart();
        UUID orderId = cart.facts().orderId();
        UUID returnId = returns.create(cart.customer(), orderId, "create-expiry-fixture", fixture.request(1)).returnId();
        returns.approveSizeExchange(cart.operations(), orderId, returnId, "approve-expiry-fixture");
        return returnId;
    }

    private String exchangeStatus(UUID returnId) {
        return jdbc.queryForObject("SELECT status FROM fulfillment_return_request WHERE public_id = ?",
                String.class, returnId);
    }

    private UUID exchangeHold(UUID returnId) {
        return jdbc.queryForObject("""
                SELECT i.exchange_reservation_public_id FROM fulfillment_return_item i JOIN fulfillment_return_request r
                ON r.id = i.return_request_id WHERE r.public_id = ?
                """, UUID.class, returnId);
    }

}
