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


class VnPayOnlineCashExternalIT extends VnPayExternalITSupport {
    @Test
    void wave3ConcurrentPickupLimitAndExpiry() throws Exception {
        Pending p = pending("w3limit", 6);
        var lines = List.of(new CartQuoteService.LineRequest(p.variantId(), 1));
        var req = new CustomerOrderService.FulfillmentRequest(PickupFulfillment.Type.PICKUP, p.locationId(), null);
        var method = com.shoecommerce.order.OnlinePaymentMethod.PAY_AT_PICKUP;
        var quotes = java.util.stream.IntStream.range(0,3).mapToObj(i -> cartPricing.quote(p.customer(),lines).id()).toList();
        var ready = new CountDownLatch(3);
        var start = new CountDownLatch(1);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var futures = quotes.stream().map(q -> executor.submit(() -> race(ready, start,
                    () -> orders.checkoutCart(p.customer(), q, lines, req, "cash-" + q, method)))).toList();
            assertThat(ready.await(10,TimeUnit.SECONDS)).isTrue();
            start.countDown();
            int accepted = 0;
            for (var future : futures) {
                var result = future.get(20,TimeUnit.SECONDS);
                if (result instanceof BusinessConflictException failure) {
                    assertThat(failure.code()).isEqualTo("UNPAID_ORDER_LIMIT");
                } else {
                    var order = (CustomerOrderService.OrderView) result;
                    accepted++;
                    assertThat(order.reservationExpiresAt()).isEqualTo(clock.instant().plusSeconds(86400));
                    assertThat(orders.checkoutCart(p.customer(), order.cartQuoteId(), lines, req,
                            "cash-" + order.cartQuoteId(), method).id()).isEqualTo(order.id());
                }
            }
            assertThat(accepted).isEqualTo(2);
        } finally { start.countDown(); }
        clock.set(clock.instant().plusSeconds(86399));
        expiry.expireForVariant(p.variantId());
        assertCashStock(p, 6, 2);
        clock.set(clock.instant().plusSeconds(1));
        orders.readOwn(p.customer(),p.order().id());
        assertCashStock(p, 6, 0);
    }

    private void assertCashStock(Pending p, int onHand, int reserved) {
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM inventory_balance b JOIN catalog_product_variant v ON b.variant_id=v.id
                JOIN org_location l ON b.location_id=l.id
                WHERE v.public_id=? AND l.public_id=? AND b.on_hand=? AND b.reserved=?
                """,Integer.class,p.variantId(),p.locationId(),onHand,reserved)).isOne();
    }

    @Test void wave3Pickup() throws Exception { cashJourney(false,false,false); }
    @Test void wave3Delivery() throws Exception { cashJourney(true,false,false); }
    @Test void wave3Refusal() throws Exception { cashJourney(true,true,false); }
    @Test void wave3RefusalRacesCollection() throws Exception { cashJourney(true,false,true); }
    @Test void wave3ExpiryRacesCollection() throws Exception { cashJourney(false,false,true); }

    private void cashJourney(boolean delivery, boolean refuse, boolean concurrent) throws Exception {
        Pending p = pending("w3" + shortId(), 4);
        orders.cancelOwn(p.customer(),p.order().id());
        var lines = List.of(new CartQuoteService.LineRequest(p.variantId(),1));
        var req = delivery ? new CustomerOrderService.FulfillmentRequest(PickupFulfillment.Type.DELIVERY,null,
                new CustomerOrderService.DeliveryRequest("Test receiver","0900000000","79","760","DEMO-760-01","Test address",null))
                : new CustomerOrderService.FulfillmentRequest(PickupFulfillment.Type.PICKUP,p.locationId(),null);
        if (delivery) {
            var now = java.time.LocalDateTime.ofInstant(clock.instant(), java.time.ZoneOffset.UTC);
            jdbc.update("""
                    INSERT INTO shipping_rate_rule(public_id,family_public_id,revision_number,status,origin_scope,
                    destination_province_code,destination_district_code,zone_code,fee_amount,priority,valid_from,created_by_account_public_id,created_at,published_at)
                    VALUES (?,?,1,'PUBLISHED','GLOBAL','79','760','INTER_PROVINCE',80000,1,?,?,?,?)
                    """,UUID.randomUUID(),UUID.randomUUID(),now.minusSeconds(1),p.customer().publicId(),now,now);
        }
        String code = "W3-" + shortId().toUpperCase(java.util.Locale.ROOT);
        if (delivery) {
            var family = UUID.randomUUID();
            jdbc.update("""
                    INSERT INTO promotion_family(public_id,acquisition_mode,normalized_code,is_publicly_discoverable,created_at)
                    VALUES (?,'CODE',?,0,?)
                    """, family, code, Timestamp.from(clock.instant()));
            voucherRevision(p.customer(),family,1,10000,1L,null);
        }
        var quote = delivery ? cartPricing.quote(p.customer(),lines,new CartQuoteService.FulfillmentQuote("DELIVERY","79","760","DEMO-760-01"),
                PromotionService.VoucherSelection.code(code))
                : cartPricing.quote(p.customer(),lines);
        var method = delivery ? com.shoecommerce.order.OnlinePaymentMethod.COD : com.shoecommerce.order.OnlinePaymentMethod.PAY_AT_PICKUP;
        var checkout = postReturn(loggedIn(p.customer()), "/api/v1/orders/cart-checkout", "cash-" + quote.id(),
                json.writeValueAsString(Map.of("quoteId",quote.id(),"items",lines,"fulfillment",req,"paymentMethod",method)));
        assertThat(checkout.statusCode()).as(checkout.body()).isEqualTo(201);
        var order = orders.checkoutCart(p.customer(),quote.id(),lines,req,"cash-" + quote.id(),method);
        assertThat(json.readTree(checkout.body()).get("id").asString()).isEqualTo(order.id().toString());
        assertThat(order.paymentMethod()).isEqualTo(method);
        assertCashStock(p,4,1);
        UUID id = transactions.execute(status -> pickupRepository.findByOrder(
                orderRepository.findLockedByPublicId(order.id()).orElseThrow()).orElseThrow().publicId());
        fulfillments.startPicking(p.operations(),id);
        fulfillments.prepare(p.operations(),id);
        if (delivery) {
            assertThat(jdbc.queryForObject("""
                    SELECT COUNT(*) FROM promotion_redemption
                    WHERE order_public_id=? AND status='RESERVED' AND hold_expires_at IS NULL
                    """, Integer.class,order.id())).isOne();
            clock.set(clock.instant().plusSeconds(90000));
            expiry.expireForVariant(p.variantId());
            fulfillments.dispatch(p.operations(),id,"dispatch-" + id);
            assertThatThrownBy(() -> orders.cancelOwn(p.customer(),order.id())).isInstanceOf(BusinessConflictException.class);
        }
        if (refuse) {
            var refusal = postReturn(loggedIn(p.operations()), "/api/v1/fulfillments/" + id + "/refuse-cod",
                    "refuse-" + id, null);
            assertThat(refusal.statusCode()).as(refusal.body()).isEqualTo(200);
            fulfillments.refuseCod(p.operations(),id,"refuse-" + id);
            assertCashStock(p,4,0);
            assertThat(orders.readOwn(p.customer(),order.id()).status()).isEqualTo("CANCELLED");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM cash_tender t JOIN commerce_order o ON t.order_id=o.id WHERE o.public_id=?",Integer.class,order.id())).isZero();
            assertThat(jdbc.queryForObject("SELECT status FROM promotion_redemption WHERE order_public_id=?",String.class,order.id()))
                    .isEqualTo("RELEASED");
            return;
        }
        var admin = bootstrapAdmin();
        String login = "cash-" + shortId() + "@example.com";
        UUID user = identities.createAccount(admin, login, PASSWORD, RoleCode.CASHIER);
        scopes.setAssignment(admin,user,order.responsibleBranchId(),p.locationId(),true);
        var cashier = principal(login);
        var register = UUID.randomUUID();
        jdbc.update("INSERT INTO pos_register(public_id,code,location_id,created_at) SELECT ?,?,id,? FROM org_location WHERE public_id=?",
                register,"REG-"+shortId(),Timestamp.from(clock.instant()),p.locationId());
        var shift = cashPos.openShift(cashier,register);
        long due = order.totalAmount();
        assertThat(cashQueue.queue(cashier)).anyMatch(task -> task.orderId().equals(order.id())
                && task.paymentMethod().equals(method.name()) && task.totalAmount() == due);
        String key = "collect-" + id;
        assertThatThrownBy(() -> fulfillments.collectCash(cashier,id,key,shift.id(),due-1))
                .isInstanceOf(BusinessConflictException.class).hasFieldOrPropertyWithValue("code","CASH_AMOUNT_MISMATCH");
        assertCashStock(p,4,1);
        if (concurrent) {
            if (!delivery) clock.set(order.reservationExpiresAt());
            var ready = new CountDownLatch(2);
            var start = new CountDownLatch(1);
            try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
                var collection = pool.submit(() -> race(ready,start,() -> fulfillments.collectCash(cashier,id,key,shift.id(),due)));
                var cancellation = pool.submit(() -> race(ready,start,() -> {
                    if (delivery) return fulfillments.refuseCod(p.operations(),id,"race-" + id);
                    expiry.expireForVariant(p.variantId());
                    return null;
                }));
                assertThat(ready.await(10,TimeUnit.SECONDS)).isTrue();
                start.countDown();
                boolean collected = !(collection.get(20,TimeUnit.SECONDS) instanceof BusinessConflictException);
                boolean cancelled = !(cancellation.get(20,TimeUnit.SECONDS) instanceof BusinessConflictException);
                assertThat(collected).isNotEqualTo(cancelled);
                if (!delivery) assertThat(collected).isFalse();
                if (cancelled) {
                    assertThat(cashPos.closeShift(cashier,shift.id()).expectedCash()).isZero();
                    assertCashStock(p,4,0);
                    assertThat(orders.readOwn(p.customer(),order.id()).status()).isEqualTo("CANCELLED");
                    return;
                }
            } finally { start.countDown(); }
        } else {
            String path = "/api/v1/fulfillments/" + id + "/collect-cash";
            String payload = json.writeValueAsString(Map.of("shiftId",shift.id(),"amount",due));
            assertThat(postReturn(loggedIn(p.operations()),path,key,payload).statusCode()).isEqualTo(403);
            var browser = loggedIn(cashier);
            var response = postReturn(browser,path,key,payload);
            assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        }
        assertThat(cashPos.closeShift(cashier,shift.id()).expectedCash()).isEqualTo(due);
        fulfillments.collectCash(cashier,id,key,shift.id(),due);
        assertCashStock(p,3,0);
        var paid = orders.readOwn(p.customer(),order.id());
        if (delivery) assertThat(jdbc.queryForObject("SELECT status FROM promotion_redemption WHERE order_public_id=?",String.class,order.id()))
                .isEqualTo("REDEEMED");
        assertThat(paid.status()).isEqualTo("PAID");
        assertThat(paid.pickupStatus()).isEqualTo(delivery ? "DELIVERED" : "PICKED_UP");
        assertThat(cashQueue.queue(cashier)).noneMatch(task -> task.orderId().equals(order.id()));
        LocalDate day = clock.instant().atZone(ZoneId.of("Asia/Ho_Chi_Minh")).toLocalDate();
        var net = reports.netSales(p.operations(),day,day.plusDays(1),p.locationId());
        assertThat(net.onlineGross()).isEqualTo(Long.toString(due));
        assertThat(net.posGross()).isEqualTo("0");
        assertThat(reports.productSales(p.operations(),day,day.plusDays(1),p.locationId()).onlineGross())
                .isEqualTo("125000");
        assertThat(reports.reconciliation(p.operations(),day,day.plusDays(1),p.locationId()).entries())
                .anyMatch(e -> e.orderId().equals(order.id()) && e.category().equals("ONLINE_CASH"));
    }

    @Test
    void persistedPickupCashMethodRejectsVnPayAndDeliveryOnlyCod() {
        Pending setup = pending("cashguard", 2);
        orders.cancelOwn(setup.customer(), setup.order().id());
        var lines = List.of(new CartQuoteService.LineRequest(setup.variantId(), 1));
        var quote = cartPricing.quote(setup.customer(), lines);
        var order = orders.checkoutCart(setup.customer(), quote.id(), lines, "cashguard-" + quote.id());
        var pickup = new CustomerOrderService.FulfillmentRequest(PickupFulfillment.Type.PICKUP, null, null);
        var cash = com.shoecommerce.order.OnlinePaymentMethod.PAY_AT_PICKUP;
        assertThatThrownBy(() -> orders.checkoutCart(setup.customer(), quote.id(), lines, pickup,
                "cashguard-" + quote.id(), cash)).isInstanceOf(BusinessConflictException.class)
                .extracting(error -> ((BusinessConflictException) error).code()).isEqualTo("IDEMPOTENCY_KEY_CONFLICT");
        String update = "UPDATE commerce_order SET online_cash_method=? WHERE public_id=?";
        assertThatThrownBy(() -> jdbc.update(update, "COD", order.id()))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class)
                .hasMessageContaining("CK_commerce_order_online_cash_method");
        for (String malformed : List.of("pay_at_pickup", "PAY_AT_PICKUP ")) {
            assertThatThrownBy(() -> jdbc.update(update, malformed, order.id()))
                    .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        }
        assertThat(jdbc.update(update, "PAY_AT_PICKUP", order.id())).isOne();
        assertThatThrownBy(() -> orders.checkoutCart(setup.customer(), quote.id(), lines, "cashguard-" + quote.id()))
                .isInstanceOf(BusinessConflictException.class)
                .extracting(error -> ((BusinessConflictException) error).code()).isEqualTo("IDEMPOTENCY_KEY_CONFLICT");
        assertThat(orders.checkoutCart(setup.customer(), quote.id(), lines, pickup, "cashguard-" + quote.id(), cash).id())
                .isEqualTo(order.id());
        assertThat(order.paymentMethod()).isEqualTo(com.shoecommerce.order.OnlinePaymentMethod.VNPAY);
        assertThat(orders.readOwn(setup.customer(), order.id()).paymentMethod())
                .isEqualTo(com.shoecommerce.order.OnlinePaymentMethod.PAY_AT_PICKUP);
        int before = jdbc.queryForObject("SELECT COUNT(*) FROM payment_attempt", Integer.class);
        assertThatThrownBy(() -> payments.initiate(setup.customer(), order.id(), "guard-" + quote.id()))
                .isInstanceOf(BusinessConflictException.class)
                .extracting(error -> ((BusinessConflictException) error).code()).isEqualTo("ORDER_NOT_PAYABLE");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM payment_attempt", Integer.class)).isEqualTo(before);
    }

}
