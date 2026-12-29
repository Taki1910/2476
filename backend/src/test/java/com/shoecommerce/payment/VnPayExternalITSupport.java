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


@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.hikari.connection-init-sql=SET LOCK_TIMEOUT 1000")
@ActiveProfiles("test")
@Import(VnPayExternalITSupport.TestClockConfiguration.class)
@EnabledIfEnvironmentVariable(named = "SPRING_DATASOURCE_URL", matches = ".+")
abstract class VnPayExternalITSupport {
    static final String PASSWORD = "Correct-Horse-42";
    static final String HASH_SECRET = "test-only-vnpay-hash-secret";
    static final String RUN_PROVIDER_PREFIX = "%08d".formatted(
            Math.floorMod(UUID.randomUUID().getMostSignificantBits(), 100_000_000L));
    static final Instant TEST_NOW = Instant.parse("2026-08-27T02:00:00Z");

    @Autowired JdbcTemplate jdbc;
    @Autowired DataSource dataSource;
    @Autowired PasswordEncoder encoder;
    @Autowired AccountUserDetailsService users;
    @Autowired IdentityAdministrationService identities;
    @Autowired ScopeAdministrationService scopes;
    @Autowired CatalogService catalog;
    @Autowired PriceQuoteService pricing;
    @Autowired CartQuoteService cartPricing;
    @Autowired PromotionService promotions;
    @Autowired CustomerOrderService orders;
    @Autowired CustomerOrderRepository orderRepository;
    @Autowired InventoryReservationService reservations;
    @Autowired InventoryAdjustmentService adjustments;
    @Autowired InventoryReceiptService receipts;
    @Autowired InventoryTransferService transfers;
    @Autowired PaymentAttemptService payments;
    @Autowired PaymentProvider provider;
    @Autowired VerifiedPaymentResultService results;
    @Autowired CheckoutHoldExpiryService expiry;
    @Autowired com.shoecommerce.pos.PosService cashPos;
    @Autowired com.shoecommerce.fulfillment.PickupWorkQueueService cashQueue;
    @Autowired PickupFulfillmentService fulfillments;
    @Autowired ReturnRequestService returns;
    @Autowired PickupFulfillmentRepository pickupRepository;
    @Autowired PickupCancellationService cancellations;
    @Autowired PickupCancellationTransactionService cancellationTransactions;
    @Autowired VoidService voids;
    @Autowired VoidAllocationRepository voidAllocations;
    @Autowired com.shoecommerce.order.OrderPaidComponents paidComponents;
    @Autowired com.shoecommerce.reporting.ReportingService reports;
    @Autowired VoidResultService voidResults;
    @Autowired RefundReconciliationService refundReconciliation;
    @Autowired DetachedRefundEvidenceService detachedRefunds;
    @Autowired ReversalConflictResolutionService conflictResolutions;
    @Autowired TestVoidProvider voidProvider;
    @Autowired TestPaymentQueryProvider queryProvider;
    @Autowired PaymentReconciliationService reconciliations;
    @Autowired TransactionTemplate transactions;
    @Autowired MutableClock clock;
    @Autowired ObjectMapper json;
    @LocalServerPort int port;

    @BeforeEach
    void resetClock() { clock.set(TEST_NOW);jdbc.update("UPDATE promotion SET status='RETIRED',retired_at=? WHERE status='PUBLISHED'",Timestamp.from(TEST_NOW)); }


    CartFlow cartFlow(String suffix, int count) {
        return cartFlow(suffix, count, null);
    }

    CartFlow deliveryCartFlow(String suffix, int count) {
        return cartFlow(suffix, count, new CustomerOrderService.FulfillmentRequest(PickupFulfillment.Type.DELIVERY, null,
                new CustomerOrderService.DeliveryRequest("Nguyen Van A", "+84 912 345 678", "79", "760", "DEMO-760-01", "12 Nguyen Hue", null)));
    }

    CartFlow cartFlow(String suffix, int count, CustomerOrderService.FulfillmentRequest fulfillment) {
        return cartFlow(suffix,count,fulfillment,0);
    }

    CartFlow cartFlow(String suffix, int count, CustomerOrderService.FulfillmentRequest fulfillment, long firstItemDiscount) {
        Pending setup = pending(suffix, 8);
        orders.cancelOwn(setup.customer(), setup.order().id());
        // Repricing at the frozen fixture instant would become effective one microsecond later.
        clock.set(clock.instant().plusSeconds(1));
        catalog.setPrice(setup.operations(), setup.variantId(), 1_490_000);
        if(firstItemDiscount>0) {
            UUID family=UUID.randomUUID(),revision=UUID.randomUUID();Timestamp now=Timestamp.from(clock.instant());
            jdbc.update("INSERT INTO promotion_family(public_id,acquisition_mode,is_publicly_discoverable,created_at) VALUES(?,'AUTOMATIC',0,?)",family,now);
            jdbc.update("INSERT INTO promotion(family_public_id,public_id,revision_number,name,status,layer,effect_type,fixed_amount,priority,valid_from,created_by_account_public_id,created_at,published_at) VALUES(?,?,1,'Paid component fixture','PUBLISHED','ITEM','ITEM_FIXED',?,100,?,?,?,?)",family,revision,firstItemDiscount,Timestamp.from(clock.instant().minusSeconds(1)),setup.customer().publicId(),now,now);
            jdbc.update("INSERT INTO promotion_product_scope(promotion_id,product_public_id) SELECT p.id,c.public_id FROM promotion p CROSS JOIN catalog_product c JOIN catalog_product_variant v ON v.product_id=c.id WHERE p.public_id=? AND v.public_id=?",revision,setup.variantId());
        }
        List<CartQuoteService.LineRequest> lines = new ArrayList<>();
        lines.add(new CartQuoteService.LineRequest(setup.variantId(), 1));
        UUID product = catalog.createProduct(setup.operations(), "Cart companion " + suffix);
        for (int index = 1; index < count; index++) {
            UUID variant = catalog.createVariant(setup.operations(), product, "CART-" + shortId(), "4" + index, "Ink");
            catalog.setPrice(setup.operations(), variant, index == 1 ? 900_000 : 400_000);
            adjustments.adjust(setup.operations(), variant, setup.locationId(), 8, "Test cart fixture", UUID.randomUUID().toString());
            catalog.publish(setup.operations(), variant);
            lines.add(new CartQuoteService.LineRequest(variant, index == 1 ? 2 : 1));
        }
        if(fulfillment!=null) jdbc.update("INSERT INTO shipping_rate_rule(public_id,family_public_id,revision_number,status,origin_scope,destination_province_code,destination_district_code,zone_code,fee_amount,priority,valid_from,created_by_account_public_id,created_at,published_at) VALUES (?,?,1,'PUBLISHED','GLOBAL','79','760','INTER_PROVINCE',80000,1,?,?,?,?)",
                UUID.randomUUID(),UUID.randomUUID(),java.sql.Timestamp.from(clock.instant().minusSeconds(1)),setup.customer().publicId(),java.sql.Timestamp.from(clock.instant()),java.sql.Timestamp.from(clock.instant()));
        var quote = fulfillment==null ? cartPricing.quote(setup.customer(), lines)
                : cartPricing.quote(setup.customer(),lines,new CartQuoteService.FulfillmentQuote("DELIVERY","79","760","DEMO-760-01"));
        var order = fulfillment == null
                ? orders.checkoutCart(setup.customer(), quote.id(), lines, "checkout-cart-" + suffix)
                : orders.checkoutCart(setup.customer(), quote.id(), lines, fulfillment, "checkout-cart-" + suffix);
        var facts = transactions.execute(status -> orderRepository.findLockedByPublicId(order.id()).orElseThrow().paymentFacts());
        var attempt = payments.initiate(setup.customer(), order.id(), "pay-" + suffix).attempt();
        return new CartFlow(setup.customer(), setup.operations(), facts, attempt);
    }

    VoucherFlow voucherFlow(String suffix,String mode,String code,Long global,long amount) {
        Pending setup=pending(suffix,4);orders.cancelOwn(setup.customer(),setup.order().id());clock.set(clock.instant().plusSeconds(1));
        UUID family=UUID.randomUUID(),claim=null;
        jdbc.update("INSERT INTO promotion_family(public_id,acquisition_mode,normalized_code,is_publicly_discoverable,created_at) VALUES(?,?,?,?,?)",family,mode,code,"CLAIMABLE".equals(mode),Timestamp.from(clock.instant()));
        UUID revision=voucherRevision(setup.customer(),family,1,amount,global,"CLAIMABLE".equals(mode)?1L:null);
        if("CLAIMABLE".equals(mode)){claim=UUID.randomUUID();jdbc.update("INSERT INTO voucher_claim(public_id,promotion_family_public_id,claimed_revision_public_id,customer_account_public_id,status,claimed_at) VALUES(?,?,?,?,'CLAIMED',?)",claim,family,revision,setup.customer().publicId(),Timestamp.from(clock.instant()));}
        var lines=List.of(new CartQuoteService.LineRequest(setup.variantId(),1));
        var selection="CODE".equals(mode)?PromotionService.VoucherSelection.code(code):PromotionService.VoucherSelection.claim(claim);
        var quote=cartPricing.quote(setup.customer(),lines,null,selection);var order=orders.checkoutCart(setup.customer(),quote.id(),lines,"voucher-"+suffix);
        var facts=transactions.execute(status->orderRepository.findLockedByPublicId(order.id()).orElseThrow().paymentFacts());
        var attempt=payments.initiate(setup.customer(),order.id(),"voucher-pay-"+suffix).attempt();
        return new VoucherFlow(new CartFlow(setup.customer(),setup.operations(),facts,attempt),family,revision,claim,code,lines,setup.otherLogin());
    }

    VoucherFlow voucherOrder(VoucherFlow source,String suffix) {
        var selection=source.code()==null?PromotionService.VoucherSelection.claim(source.claim()):PromotionService.VoucherSelection.code(source.code());
        var quote=cartPricing.quote(source.flow().customer(),source.lines(),null,selection);var order=orders.checkoutCart(source.flow().customer(),quote.id(),source.lines(),"voucher-"+suffix);
        var facts=transactions.execute(status->orderRepository.findLockedByPublicId(order.id()).orElseThrow().paymentFacts());
        var attempt=payments.initiate(source.flow().customer(),order.id(),"voucher-pay-"+suffix).attempt();
        return new VoucherFlow(new CartFlow(source.flow().customer(),source.flow().operations(),facts,attempt),source.family(),source.revision(),source.claim(),source.code(),source.lines(),source.otherLogin());
    }

    UUID voucherRevision(SessionPrincipal customer,UUID family,int number,long amount,Long global){return voucherRevision(customer,family,number,amount,global,1L);}
    UUID voucherRevision(SessionPrincipal customer,UUID family,int number,long amount,Long global,Long customerLimit){UUID revision=UUID.randomUUID();Timestamp now=Timestamp.from(clock.instant());jdbc.update("INSERT INTO promotion(family_public_id,public_id,revision_number,name,status,layer,effect_type,fixed_amount,global_usage_limit,per_customer_usage_limit,priority,valid_from,created_by_account_public_id,created_at,published_at,customer_summary,customer_terms) VALUES(?,?,?,?,'PUBLISHED','ORDER_AUTOMATIC','ORDER_FIXED',?,?,?,100,?,?,?,?,?,?)",family,revision,number,"Voucher snapshot "+number,amount,global,customerLimit,Timestamp.from(clock.instant().minusSeconds(1)),customer.publicId(),now,now,"Historical summary","Historical terms");return revision;}

    PaymentProvider.VerifiedResult cartSuccess(CartFlow cart) {
        return provider.verify(signedCallback(cart.attempt().merchantTransactionReference(),
                Long.toUnsignedString(UUID.randomUUID().getLeastSignificantBits()), cart.facts().totalAmount(), "00", "00"));
    }

    List<Balance> cartBalances(CartFlow cart) {
        return cart.facts().items().stream().map(item -> jdbc.queryForObject(
                "SELECT on_hand, reserved, on_hand - reserved FROM inventory_balance WHERE variant_id = (SELECT id FROM catalog_product_variant WHERE public_id = ?) AND location_id = (SELECT id FROM org_location WHERE public_id = ?)",
                (rs, row) -> new Balance(rs.getLong(1), rs.getLong(2), rs.getLong(3)), item.variantId(), item.locationId())).toList();
    }

    void assertCartState(CartFlow cart, String orderStatus, String reservationStatus) {
        assertThat(orders.readOwn(cart.customer(), cart.facts().orderId()).status()).isEqualTo(orderStatus);
        assertThat(cart.facts().reservationIds()).allSatisfy(id ->
                assertThat(reservations.readOwn(cart.customer(), id).status()).isEqualTo(reservationStatus));
    }

    void assertCartAllocations(CartFlow cart, int generation, String status) {
        var rows = jdbc.query("""
                SELECT a.component_public_id, a.amount, a.status FROM payment_void_allocation a
                JOIN payment_void_attempt attempts ON attempts.id = a.void_attempt_id
                JOIN payment_void_operation operations ON operations.id = attempts.void_operation_id
                WHERE operations.order_public_id = ? AND attempts.generation = ?
                """, (rs, row) -> new Component(rs.getObject(1, UUID.class), rs.getLong(2), rs.getString(3)),
                cart.facts().orderId(), generation);
        assertThat(rows).hasSize(cart.facts().items().size());
        assertThat(rows).containsExactlyInAnyOrderElementsOf(cart.facts().items().stream()
                .map(item -> new Component(item.orderItemId(), item.totalAmount(), status)).toList());
    }

    void assertCartMovements(CartFlow cart, String type, int expected) {
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM inventory_stock_movement WHERE order_public_id = ? AND operation_type = ?",
                Integer.class, cart.facts().orderId(), type)).isEqualTo(expected);
        assertThat(jdbc.queryForObject("SELECT COUNT(DISTINCT reservation_public_id) FROM inventory_stock_movement WHERE order_public_id = ? AND operation_type = ?",
                Integer.class, cart.facts().orderId(), type)).isEqualTo(expected);
    }

    record Component(UUID id, long amount, String status) { }
    record CartFlow(SessionPrincipal customer, SessionPrincipal operations, CustomerOrder.PaymentFacts facts,
            PaymentAttemptService.PaymentAttemptView attempt) { }
    record VoucherFlow(CartFlow flow,UUID family,UUID revision,UUID claim,String code,List<CartQuoteService.LineRequest> lines,String otherLogin){}

    Flow flow(String suffix, long stock) {
        Pending pending = pending(suffix, stock,false);
        var attempt = payments.initiate(pending.customer(), pending.order().id(), "pay-" + suffix).attempt();
        return new Flow(pending.variantId(), pending.locationId(), pending.customer(), pending.operations(), pending.order().id(),
                pending.order().reservationId(), pending.order().reservationExpiresAt(), attempt);
    }
    Flow promotedFlow(String suffix,long stock){
        Pending pending=pending(suffix,stock,true);var attempt=payments.initiate(pending.customer(),pending.order().id(),"pay-"+suffix).attempt();
        return new Flow(pending.variantId(),pending.locationId(),pending.customer(),pending.operations(),pending.order().id(),pending.order().reservationId(),pending.order().reservationExpiresAt(),attempt);
    }

    Flow paidFlow(String suffix, long stock) {
        Flow flow = flow(suffix, stock);
        assertThat(results.apply(verified(flow, Long.toString(Math.abs(UUID.randomUUID().getLeastSignificantBits())),
                125_000, "00", "00"))).isEqualTo(VerifiedPaymentResultService.Result.APPLIED);
        return flow;
    }

    Pending pending(String suffix, long stock) {
        return pending(suffix,stock,false);
    }
    Pending pending(String suffix, long stock,boolean promoted) {
        SessionPrincipal admin = bootstrapAdmin();
        String operationsLogin = "v10-" + suffix + "-ops-" + UUID.randomUUID() + "@example.com";
        String customerLogin = "v10-" + suffix + "-customer-" + UUID.randomUUID() + "@example.com";
        String otherLogin = "v10-" + suffix + "-other-" + UUID.randomUUID() + "@example.com";
        UUID operationsId = identities.createAccount(admin, operationsLogin, PASSWORD, RoleCode.OPERATIONS);
        identities.createAccount(admin, customerLogin, PASSWORD, RoleCode.CUSTOMER);
        identities.createAccount(admin, otherLogin, PASSWORD, RoleCode.CUSTOMER);
        UUID branch = scopes.createBranch(admin, "V10-" + suffix + "-" + shortId(), "VNPAY branch");
        UUID location = scopes.createLocation(admin, branch, "FLOOR-" + shortId(), "Sales floor");
        scopes.setAssignment(admin, operationsId, branch, location, true);
        SessionPrincipal operations = principal(operationsLogin);
        SessionPrincipal customer = principal(customerLogin);
        UUID product = catalog.createProduct(operations, "VNPAY Runner " + suffix);
        UUID variant = catalog.createVariant(operations, product, "V10-" + suffix + "-" + shortId(), "42", "Ink");
        catalog.setPrice(operations, variant, 125_000);
        adjustments.adjust(operations, variant, location, stock, "Test fixture", UUID.randomUUID().toString());
        catalog.publish(operations, variant);
        if(promoted){Timestamp now=Timestamp.from(clock.instant());UUID promotion=UUID.randomUUID(),family=UUID.randomUUID();jdbc.update("INSERT INTO promotion_family(public_id,acquisition_mode,normalized_code,is_publicly_discoverable,created_at) VALUES(?,'AUTOMATIC',NULL,0,?)",family,now);jdbc.update("INSERT INTO promotion(family_public_id,public_id,revision_number,name,status,layer,effect_type,fixed_amount,global_usage_limit,priority,valid_from,created_by_account_public_id,created_at,published_at) VALUES(?,?,1,?,'PUBLISHED','ITEM','ITEM_FIXED',10000,1,100,?,?,?,?)",family,promotion,"Payment promotion "+suffix,Timestamp.from(clock.instant().minusSeconds(1)),customer.publicId(),now,now);jdbc.update("INSERT INTO promotion_product_scope(promotion_id,product_public_id) SELECT id,? FROM promotion WHERE public_id=?",product,promotion);}
        CustomerOrderService.OrderView order;
        if(promoted){var lines=List.of(new CartQuoteService.LineRequest(variant,1));var quote=cartPricing.quote(customer,lines);order=orders.checkoutCart(customer,quote.id(),lines,"checkout-"+suffix);}
        else {var quote=pricing.quote(customer, variant);order=orders.checkout(customer,quote.id(),"checkout-"+suffix);}
        return new Pending(variant, location, customer, operations, customerLogin, otherLogin, order);
    }
    String redemption(Flow flow){return jdbc.queryForObject("SELECT status FROM promotion_redemption WHERE order_public_id=?",String.class,flow.orderId());}
    String redemption(CartFlow flow){return jdbc.queryForObject("SELECT status FROM promotion_redemption WHERE order_public_id=?",String.class,flow.facts().orderId());}
    Object race(CountDownLatch ready,CountDownLatch start,java.util.concurrent.Callable<?> action)throws Exception{ready.countDown();await(start);try{return action.call();}catch(BusinessConflictException conflict){return conflict;}}

    PaymentProvider.VerifiedResult verified(Flow flow, String transactionNo, long amount,
            String response, String status) {
        return provider.verify(signedCallback(flow.attempt().merchantTransactionReference(),
                transactionNo, amount, response, status));
    }
    Map<String, String> callback(Flow flow, String transactionNo, long amount,
            String response, String status) {
        return callback(flow.attempt().merchantTransactionReference(), transactionNo, amount, response, status);
    }
    Map<String, String> signedCallback(String reference, String transactionNo, long amount,
            String response, String status) {
        Map<String, String> callback = callback(reference, transactionNo, amount, response, status);
        sign(callback);
        return callback;
    }
    Map<String, String> callback(String reference, String transactionNo, long amount,
            String response, String status) {
        Map<String, String> values = new LinkedHashMap<>();
        values.put("vnp_TmnCode", "TESTTMNCODE");
        values.put("vnp_TxnRef", reference);
        values.put("vnp_Amount", Long.toString(Math.multiplyExact(amount, 100)));
        values.put("vnp_CurrCode", "VND");
        values.put("vnp_ResponseCode", response);
        values.put("vnp_TransactionStatus", status);
        values.put("vnp_TransactionNo", RUN_PROVIDER_PREFIX
                + transactionNo.substring(Math.max(0, transactionNo.length() - 7)));
        values.put("vnp_PayDate", "20260827090500");
        return values;
    }
    static void sign(Map<String, String> values) {
        values.remove("vnp_SecureHash");
        String canonical = VnPayPaymentProvider.canonical(values);
        try {
            Mac mac = Mac.getInstance("HmacSHA512");
            mac.init(new SecretKeySpec(HASH_SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA512"));
            values.put("vnp_SecureHash", HexFormat.of().formatHex(
                    mac.doFinal(canonical.getBytes(StandardCharsets.UTF_8))));
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException(exception);
        }
    }

    List<String> returnEvents(UUID orderId, UUID sourceId) {
        return jdbc.queryForList("""
                SELECT event_type FROM notification_delivery WHERE order_public_id = ? AND source_public_id = ?
                """, String.class, orderId, sourceId);
    }

    void assertPending(Flow flow) {
        assertThat(payments.readOwn(flow.customer(), flow.attempt().id()).status()).isEqualTo("PENDING");
        assertPendingOrderAndReservation(flow);
    }
    void assertPendingOrderAndReservation(Flow flow) {
        assertThat(orders.readOwn(flow.customer(), flow.orderId()).status()).isEqualTo("PENDING_PAYMENT");
        assertThat(reservations.readOwn(flow.customer(), flow.reservationId()).status()).isEqualTo("ADOPTED");
    }
    void assertPaidCommitted(Flow flow) {
        assertThat(orders.readOwn(flow.customer(), flow.orderId()).status()).isEqualTo("PAID");
        assertThat(reservations.readOwn(flow.customer(), flow.reservationId()).status()).isEqualTo("COMMITTED");
        assertThat(payments.readOwn(flow.customer(), flow.attempt().id()).status()).isEqualTo("SUCCEEDED");
        assertThat(balance(flow)).isEqualTo(new Balance(1, 1, 0));
    }
    Balance balance(Flow flow) {
        return jdbc.queryForObject("SELECT on_hand, reserved, on_hand - reserved FROM inventory_balance "
                        + "WHERE variant_id = (SELECT id FROM catalog_product_variant WHERE public_id = ?) "
                        + "AND location_id = (SELECT id FROM org_location WHERE public_id = ?)",
                (rs, row) -> new Balance(rs.getLong(1), rs.getLong(2), rs.getLong(3)),
                flow.variantId(), flow.locationId());
    }
    int movementCount(Flow flow, String type) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM inventory_stock_movement WHERE order_public_id = ? AND operation_type = ?",
                Integer.class, flow.orderId(), type);
    }
    int movementTotal(Flow flow) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM inventory_stock_movement WHERE order_public_id = ?",
                Integer.class, flow.orderId());
    }
    int voidCount(Flow flow) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM payment_void_operation WHERE order_public_id = ?",
                Integer.class, flow.orderId());
    }
    int voidAttemptCount(Flow flow) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM payment_void_attempt attempts JOIN payment_void_operation operations ON operations.id = attempts.void_operation_id WHERE operations.order_public_id = ?",
                Integer.class, flow.orderId());
    }
    String fulfillmentStatus(Flow flow) {
        return jdbc.queryForObject("SELECT status FROM pickup_fulfillment WHERE order_id = (SELECT id FROM commerce_order WHERE public_id = ?)",
                String.class, flow.orderId());
    }
    String allocationStatus(Flow flow, int generation) {
        return jdbc.queryForObject("SELECT allocations.status FROM payment_void_allocation allocations JOIN payment_void_attempt attempts ON attempts.id = allocations.void_attempt_id JOIN payment_void_operation operations ON operations.id = attempts.void_operation_id WHERE operations.order_public_id = ? AND attempts.generation = ?",
                String.class, flow.orderId(), generation);
    }

    SessionPrincipal bootstrapAdmin() {
        UUID id = UUID.randomUUID();
        String login = "v10-admin-" + id + "@example.com";
        Timestamp now = Timestamp.from(clock.instant());
        jdbc.update("INSERT INTO iam_user_account(public_id, login_normalized, password_hash, status, auth_version, entity_version, created_at, updated_at) "
                        + "VALUES (?, ?, ?, 'ENABLED', 1, 0, ?, ?)",
                id, login, encoder.encode(PASSWORD), now, now);
        jdbc.update("INSERT INTO iam_account_role(account_id, role_id) SELECT accounts.id, roles.id "
                        + "FROM iam_user_account accounts CROSS JOIN iam_role_bundle roles "
                        + "WHERE accounts.public_id = ? AND roles.code = 'ADMINISTRATOR'", id);
        return principal(login);
    }
    SessionPrincipal principal(String login) {
        SessionPrincipal principal = (SessionPrincipal) users.loadUserByUsername(login);
        principal.eraseCredentials();
        return principal;
    }

    HttpResponse<String> initiate(Browser browser, UUID orderId, String key) throws Exception {
        Csrf csrf = csrf(browser);
        return browser.client.send(HttpRequest.newBuilder(uri("/api/v1/orders/" + orderId + "/payments"))
                .header("Idempotency-Key", key).header(csrf.header(), csrf.token())
                .POST(HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.ofString());
    }
    HttpResponse<String> reconcile(Browser browser, UUID attemptId, String key) throws Exception {
        Csrf csrf = csrf(browser);
        return browser.client.send(HttpRequest.newBuilder(
                uri("/api/v1/operations/payment-attempts/" + attemptId + "/reconcile"))
                .header("Idempotency-Key", key).header(csrf.header(), csrf.token())
                .POST(HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.ofString());
    }
    void login(Browser browser, String username) throws Exception {
        Csrf csrf = csrf(browser);
        String body = "username=" + URLEncoder.encode(username, StandardCharsets.UTF_8) + "&password=" + PASSWORD;
        HttpResponse<String> response = browser.client.send(HttpRequest.newBuilder(uri("/api/v1/auth/login"))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .header(csrf.header(), csrf.token())
                .POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(200);
    }
    Csrf csrf(Browser browser) throws Exception {
        JsonNode node = json.readTree(browser.client.send(HttpRequest.newBuilder(uri("/api/v1/auth/csrf")).GET().build(),
                HttpResponse.BodyHandlers.ofString()).body());
        return new Csrf(node.get("headerName").asString(), node.get("token").asString());
    }
    HttpResponse<String> getPublic(String path) throws Exception {
        return HttpClient.newHttpClient().send(HttpRequest.newBuilder(uri(path)).GET().build(),
                HttpResponse.BodyHandlers.ofString());
    }
    static String query(Map<String, String> values) {
        return values.entrySet().stream()
                .map(entry -> URLEncoder.encode(entry.getKey(), StandardCharsets.UTF_8) + "="
                        + URLEncoder.encode(entry.getValue(), StandardCharsets.UTF_8))
                .reduce((left, right) -> left + "&" + right).orElse("");
    }
    URI uri(String path) { return URI.create("http://localhost:" + port + path); }
    static void await(CountDownLatch latch) {
        try {
            if (!latch.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("Timed out waiting for test coordination");
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(exception);
        }
    }
    static String shortId() { return UUID.randomUUID().toString().substring(0, 8); }

    static final class Browser {
        final HttpClient client = HttpClient.newBuilder()
                .cookieHandler(new CookieManager(null, CookiePolicy.ACCEPT_ALL))
                .followRedirects(HttpClient.Redirect.NEVER).build();
    }
    record Csrf(String header, String token) { }
    record Balance(long onHand, long reserved, long available) { }
    record Pending(UUID variantId, UUID locationId, SessionPrincipal customer, SessionPrincipal operations,
            String customerLogin, String otherLogin, CustomerOrderService.OrderView order) { }
    record Flow(UUID variantId, UUID locationId, SessionPrincipal customer, SessionPrincipal operations, UUID orderId,
            UUID reservationId, Instant expiresAt, PaymentAttemptService.PaymentAttemptView attempt) { }

    Browser loggedIn(SessionPrincipal actor) throws Exception {
        Browser browser = new Browser();
        login(browser, actor.getUsername());
        return browser;
    }

    HttpResponse<String> postReturn(Browser browser, String path, String key, String body) throws Exception {
        Csrf token = csrf(browser);
        var request = HttpRequest.newBuilder(uri(path)).header(token.header(), token.token());
        if (key != null) request.header("Idempotency-Key", key);
        if (body != null) request.header("Content-Type", "application/json");
        return browser.client.send(request.POST(body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body))
                .build(), HttpResponse.BodyHandlers.ofString());
    }

    UUID receivedRefundReturn(CartFlow cart, CustomerOrder.ItemFacts item, String key) {
        return receivedRefundReturn(cart, item, item.quantity(), key);
    }

    UUID receivedRefundReturn(CartFlow cart, CustomerOrder.ItemFacts item, long quantity, String key) {
        return receivedRefundReturn(cart, List.of(new ReturnRequestService.Line(item.orderItemId(), quantity, null)), key);
    }

    UUID receivedRefundReturn(CartFlow cart, List<ReturnRequestService.Line> items, String key) {
        UUID orderId = cart.facts().orderId();
        UUID returnId = returns.create(cart.customer(), orderId, "create-" + key, new ReturnRequestService.Create(
                ReturnRequestService.Kind.REFUND_RETURN, "Return inspection", items)).returnId();
        returns.approveRefundReturn(cart.operations(), orderId, returnId, "approve-" + key);
        returns.receiveRefundReturn(cart.operations(), orderId, returnId, "receive-" + key);
        return returnId;
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class TestClockConfiguration {
        @Bean @Primary MutableClock mutableClock() { return new MutableClock(TEST_NOW); }
    }
    static final class MutableClock extends Clock {
        private final AtomicReference<Instant> current;
        private final ZoneId zone;
        private final ThreadLocal<Runnable> beforeNextRead = new ThreadLocal<>();
        MutableClock(Instant initial) { this(new AtomicReference<>(initial), ZoneOffset.UTC); }
        private MutableClock(AtomicReference<Instant> current, ZoneId zone) {
            this.current = current; this.zone = zone;
        }
        void set(Instant instant) { current.set(instant); }
        // The handover reads the clock after locking Order and Fulfillment inside its own transaction.
        void pauseNextRead(CountDownLatch reached, CountDownLatch proceed) {
            beforeNextRead.set(() -> {
                reached.countDown();
                await(proceed);
            });
        }
        void pauseOnRead(int read, CountDownLatch reached, CountDownLatch proceed) {
            if (read == 1) pauseNextRead(reached, proceed);
            else beforeNextRead.set(() -> pauseOnRead(read - 1, reached, proceed));
        }
        @Override public ZoneId getZone() { return zone; }
        @Override public Clock withZone(ZoneId zone) { return new MutableClock(current, zone); }
        @Override public Instant instant() {
            Runnable pause = beforeNextRead.get();
            if (pause != null) {
                beforeNextRead.remove();
                pause.run();
            }
            return current.get();
        }
    }
}
