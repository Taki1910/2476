package com.shoecommerce.notification;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.shoecommerce.branch.ScopeAdministrationService;
import com.shoecommerce.catalog.CatalogService;
import com.shoecommerce.fulfillment.PickupFulfillment;
import com.shoecommerce.fulfillment.PickupFulfillmentService;
import com.shoecommerce.fulfillment.PickupWorkQueueService;
import com.shoecommerce.identity.AccountUserDetailsService;
import com.shoecommerce.identity.IdentityAdministrationService;
import com.shoecommerce.identity.PermissionCode;
import com.shoecommerce.identity.RoleCode;
import com.shoecommerce.identity.SessionPrincipal;
import com.shoecommerce.inventory.InventoryAdjustmentService;
import com.shoecommerce.order.CustomerOrderService;
import com.shoecommerce.order.OnlinePaymentMethod;
import com.shoecommerce.pos.PosService;
import com.shoecommerce.pricing.CartQuoteService;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "SPRING_DATASOURCE_URL", matches = ".+")
class NotificationExternalIT {
    private static final String PASSWORD = "Correct-Horse-42";

    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @Autowired PasswordEncoder encoder;
    @Autowired PlatformTransactionManager transactionManager;
    @Autowired AccountUserDetailsService users;
    @Autowired IdentityAdministrationService identities;
    @Autowired ScopeAdministrationService scopes;
    @Autowired CatalogService catalog;
    @Autowired InventoryAdjustmentService adjustments;
    @Autowired CartQuoteService cartQuotes;
    @Autowired CustomerOrderService orders;
    @Autowired PickupFulfillmentService fulfillments;
    @Autowired PickupWorkQueueService workQueue;
    @Autowired PosService pos;
    @Autowired NotificationIntents intents;
    @Autowired NotificationDeliveryService delivery;
    @LocalServerPort int port;

    @Test
    void recordsAndDeliversPickupCashLifecycleAndEnforcesHttpIsolationAndCsrf() throws Exception {
        Fixture fixture = fixture();
        var demand = List.of(new CartQuoteService.LineRequest(fixture.variantId(), 1));
        var quote = cartQuotes.quote(fixture.customerA(), demand,
                new CartQuoteService.FulfillmentQuote("PICKUP", null, null, null));
        var order = orders.checkoutCart(fixture.customerA(), quote.id(), demand,
                new CustomerOrderService.FulfillmentRequest(PickupFulfillment.Type.PICKUP, fixture.locationId(), null),
                "notif-pickup-" + shortId(), OnlinePaymentMethod.PAY_AT_PICKUP);
        var fulfillmentId = workQueue.queue(fixture.ops()).stream()
                .filter(item -> item.orderId().equals(order.id()))
                .findFirst().orElseThrow().fulfillmentId();

        fulfillments.startPicking(fixture.ops(), fulfillmentId);
        fulfillments.prepare(fixture.ops(), fulfillmentId);
        var shift = pos.openShift(fixture.ops(), fixture.registerId());
        fulfillments.collectCash(fixture.ops(), fulfillmentId, "collect-" + shortId(), shift.id(), order.totalAmount());

        assertThat(eventTypesForOrder(order.id()))
                .containsExactlyInAnyOrder("ORDER_CONFIRMED", "READY_FOR_PICKUP", "PAYMENT_RECEIVED", "PICKED_UP");

        // Unsent PENDING rows are invisible in the customer inbox.
        Browser browserA = login(fixture.customerALogin());
        Browser browserB = login(fixture.customerBLogin());
        assertThat(getJson(browserA, "/api/v1/notifications/unread-count").get("unreadCount").asLong()).isZero();

        int processed = delivery.processDue();
        assertThat(processed).isGreaterThanOrEqualTo(4);

        HttpResponse<String> pageResp = get(browserA, "/api/v1/notifications?page=0&size=2");
        assertThat(pageResp.statusCode()).isEqualTo(200);
        assertThat(pageResp.headers().firstValue("Cache-Control")).contains("no-store");
        JsonNode page0 = json.readTree(pageResp.body());
        assertThat(page0.get("unreadCount").asLong()).isEqualTo(4);
        assertThat(page0.get("hasNext").asBoolean()).isTrue();
        assertThat(page0.get("items")).hasSize(2);
        String notificationId = page0.get("items").get(0).get("id").asString();
        assertThat(page0.get("items").get(0).get("orderReference").asString())
                .isEqualTo("SC-" + order.id().toString().substring(0, 8).toUpperCase());

        // CSRF is required on POST /{id}/read.
        assertThat(postEmpty(browserA, "/api/v1/notifications/" + notificationId + "/read", false).statusCode())
                .isEqualTo(403);
        // Foreign customer receives the same 404.
        assertThat(postEmpty(browserB, "/api/v1/notifications/" + notificationId + "/read", true).statusCode())
                .isEqualTo(404);
        assertThat(postEmpty(browserB, "/api/v1/notifications/" + UUID.randomUUID() + "/read", true).statusCode())
                .isEqualTo(404);
        // Mark read twice is idempotent and preserves the first read_at timestamp.
        HttpResponse<String> firstRead = postEmpty(browserA, "/api/v1/notifications/" + notificationId + "/read", true);
        assertThat(firstRead.statusCode()).isEqualTo(200);
        assertThat(json.readTree(firstRead.body()).get("unreadCount").asLong()).isEqualTo(3);
        LocalDateTime firstReadAt = jdbc.queryForObject(
                "SELECT read_at FROM notification_delivery WHERE public_id = ?",
                LocalDateTime.class, UUID.fromString(notificationId));
        HttpResponse<String> replayRead = postEmpty(browserA, "/api/v1/notifications/" + notificationId + "/read", true);
        assertThat(replayRead.statusCode()).isEqualTo(200);
        assertThat(json.readTree(replayRead.body()).get("unreadCount").asLong()).isEqualTo(3);
        LocalDateTime replayReadAt = jdbc.queryForObject(
                "SELECT read_at FROM notification_delivery WHERE public_id = ?",
                LocalDateTime.class, UUID.fromString(notificationId));
        assertThat(replayReadAt).isEqualTo(firstReadAt);
    }

    @Test
    void rollsBackOnFailureDeduplicatesConcurrentlyRecoversExpiredLeaseAndBoundsRetries() throws Exception {
        Fixture fixture = fixture();
        var demand = List.of(new CartQuoteService.LineRequest(fixture.variantId(), 1));
        var quote = cartQuotes.quote(fixture.customerA(), demand,
                new CartQuoteService.FulfillmentQuote("PICKUP", null, null, null));
        var order = orders.checkoutCart(fixture.customerA(), quote.id(), demand,
                new CustomerOrderService.FulfillmentRequest(PickupFulfillment.Type.PICKUP, fixture.locationId(), null),
                "notif-tx-" + shortId(), OnlinePaymentMethod.PAY_AT_PICKUP);

        // Rollback leaves no notification row.
        UUID rolledBackSource = UUID.randomUUID();
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        tx.executeWithoutResult(status -> {
            intents.record(order.id(), "PAYMENT_RECEIVED", rolledBackSource);
            status.setRollbackOnly();
        });
        assertThat(countFor(order.id(), "PAYMENT_RECEIVED", rolledBackSource)).isZero();

        // Concurrent duplicate inserts produce exactly one row.
        UUID dedupeSource = UUID.randomUUID();
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<?> a = executor.submit(() -> {
                ready.countDown();
                try { go.await(5, TimeUnit.SECONDS); } catch (InterruptedException e) { throw new IllegalStateException(e); }
                tx.executeWithoutResult(s -> intents.record(order.id(), "PAYMENT_RECEIVED", dedupeSource));
            });
            Future<?> b = executor.submit(() -> {
                ready.countDown();
                try { go.await(5, TimeUnit.SECONDS); } catch (InterruptedException e) { throw new IllegalStateException(e); }
                tx.executeWithoutResult(s -> intents.record(order.id(), "PAYMENT_RECEIVED", dedupeSource));
            });
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            go.countDown();
            a.get(20, TimeUnit.SECONDS);
            b.get(20, TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
            executor.awaitTermination(10, TimeUnit.SECONDS);
        }
        assertThat(countFor(order.id(), "PAYMENT_RECEIVED", dedupeSource)).isEqualTo(1);

        // Expired lease is reclaimed and stale token is fenced.
        long rowId = jdbc.queryForObject(
                "SELECT id FROM notification_delivery WHERE order_public_id = ? AND source_public_id = ?",
                Long.class, order.id(), dedupeSource);
        UUID staleToken = UUID.randomUUID();
        jdbc.update("""
                UPDATE notification_delivery
                SET delivery_state = 'CLAIMED', claim_token = ?, next_attempt_at = ?
                WHERE id = ?
                """, staleToken, LocalDateTime.now(ZoneOffset.UTC).minusMinutes(5), rowId);
        var reclaimed = delivery.claimDue(50);
        var match = reclaimed.stream().filter(i -> i.id() == rowId).findFirst().orElseThrow();
        assertThat(match.claimToken()).isNotEqualTo(staleToken);
        assertThat(delivery.completeSent(rowId, staleToken)).isFalse();
        assertThat(delivery.completeSent(rowId, match.claimToken())).isTrue();

        // Five consecutive failures transition cleanly to terminal FAILED with next_attempt_at NULL.
        UUID failSource = UUID.randomUUID();
        tx.executeWithoutResult(s -> intents.record(order.id(), "READY_FOR_PICKUP", failSource));
        long failId = jdbc.queryForObject(
                "SELECT id FROM notification_delivery WHERE order_public_id = ? AND source_public_id = ?",
                Long.class, order.id(), failSource);
        for (int attempt = 1; attempt <= NotificationDeliveryService.MAX_FAILURES; attempt++) {
            UUID token = UUID.randomUUID();
            jdbc.update("""
                    UPDATE notification_delivery
                    SET delivery_state = 'CLAIMED', claim_token = ?, next_attempt_at = ?
                    WHERE id = ?
                    """, token, LocalDateTime.now(ZoneOffset.UTC).plusMinutes(2), failId);
            assertThat(delivery.recordFailure(failId, token)).isTrue();
        }
        var terminal = jdbc.queryForMap(
                "SELECT delivery_state, failures, claim_token, next_attempt_at FROM notification_delivery WHERE id = ?",
                failId);
        assertThat(terminal.get("delivery_state")).isEqualTo("FAILED");
        assertThat(((Number) terminal.get("failures")).intValue()).isEqualTo(NotificationDeliveryService.MAX_FAILURES);
        assertThat(terminal.get("claim_token")).isNull();
        assertThat(terminal.get("next_attempt_at")).isNull();
    }

    @Test
    void doesNotEmitReadyForPickupWhenPreparingDeliveryOrder() {
        Fixture fixture = fixture();
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        jdbc.update("""
                INSERT INTO shipping_rate_rule(public_id, family_public_id, revision_number, status, origin_scope,
                    origin_location_public_id, destination_province_code, destination_district_code, zone_code,
                    fee_amount, priority, valid_from, created_by_account_public_id, created_at, published_at)
                VALUES (?, ?, 1, 'PUBLISHED', 'LOCATION', ?, '01', 'VN01', 'LOCAL_CORE', 30000, 1, ?, ?, ?, ?)
                """, UUID.randomUUID(), UUID.randomUUID(), fixture.locationId(), now.minusSeconds(1),
                fixture.ops().publicId(), now, now);
        var demand = List.of(new CartQuoteService.LineRequest(fixture.variantId(), 1));
        var quote = cartQuotes.quote(fixture.customerA(), demand,
                new CartQuoteService.FulfillmentQuote("DELIVERY", "01", "VN01", "00004"));
        var order = orders.checkoutCart(fixture.customerA(), quote.id(), demand,
                new CustomerOrderService.FulfillmentRequest(PickupFulfillment.Type.DELIVERY, null,
                        new CustomerOrderService.DeliveryRequest("An", "0901234567", "01", "VN01", "00004", "12 Street", "")),
                "notif-del-" + shortId(), OnlinePaymentMethod.COD);
        var fulfillmentId = workQueue.queue(fixture.ops()).stream()
                .filter(item -> item.orderId().equals(order.id()))
                .findFirst().orElseThrow().fulfillmentId();

        fulfillments.startPicking(fixture.ops(), fulfillmentId);
        fulfillments.prepare(fixture.ops(), fulfillmentId);
        assertThat(eventTypesForOrder(order.id())).doesNotContain("READY_FOR_PICKUP");

        fulfillments.dispatch(fixture.ops(), fulfillmentId, "dispatch-" + shortId());
        assertThat(eventTypesForOrder(order.id())).contains("OUT_FOR_DELIVERY");

        fulfillments.refuseCod(fixture.ops(), fulfillmentId, "refuse-" + shortId());
        assertThat(eventTypesForOrder(order.id())).contains("ORDER_CANCELLED");
    }

    private List<String> eventTypesForOrder(UUID orderId) {
        return jdbc.queryForList(
                "SELECT event_type FROM notification_delivery WHERE order_public_id = ?",
                String.class, orderId);
    }

    private int countFor(UUID orderId, String eventType, UUID sourceId) {
        return jdbc.queryForObject("""
                SELECT COUNT(*) FROM notification_delivery
                WHERE order_public_id = ? AND event_type = ? AND source_public_id = ?
                """, Integer.class, orderId, eventType, sourceId);
    }

    private Fixture fixture() {
        String tag = shortId();
        SessionPrincipal admin = bootstrapAdministrator("n-admin-" + tag + "@example.test");
        UUID branch = scopes.createBranch(admin, "NB" + tag, "Notif Branch " + tag);
        UUID location = scopes.createLocation(admin, branch, "NL" + tag, "Notif Floor " + tag);
        UUID register = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO pos_register(public_id, code, location_id, enabled, created_at)
                SELECT ?, ?, id, 1, ? FROM org_location WHERE public_id = ?
                """, register, "NR" + tag, LocalDateTime.now(ZoneOffset.UTC), location);
        String opsLogin = "n-ops-" + tag + "@example.test";
        UUID opsAccount = identities.createAccount(admin, opsLogin, PASSWORD, RoleCode.OPERATIONS);
        identities.setDirectPermission(admin, opsAccount, PermissionCode.POS_SELL, true);
        scopes.setAssignment(admin, opsAccount, branch, location, true);
        String customerALogin = "n-ca-" + tag + "@example.test";
        String customerBLogin = "n-cb-" + tag + "@example.test";
        identities.createAccount(admin, customerALogin, PASSWORD, RoleCode.CUSTOMER);
        identities.createAccount(admin, customerBLogin, PASSWORD, RoleCode.CUSTOMER);
        SessionPrincipal ops = principal(opsLogin);
        SessionPrincipal customerA = principal(customerALogin);
        UUID product = catalog.createProduct(ops, "Notif Shoe " + tag);
        UUID variant = catalog.createVariant(ops, product, "NS-" + tag, "41", "Black");
        catalog.setPrice(ops, variant, 500_000L);
        adjustments.adjust(ops, variant, location, 10, "seed", "seed-n-" + tag);
        catalog.publish(ops, variant);
        return new Fixture(ops, customerA, customerALogin, customerBLogin, location, register, variant);
    }

    private SessionPrincipal bootstrapAdministrator(String login) {
        UUID id = UUID.randomUUID();
        Timestamp now = Timestamp.from(Instant.now());
        jdbc.update("INSERT INTO iam_user_account(public_id,login_normalized,password_hash,status,auth_version,entity_version,created_at,updated_at) VALUES (?,?,?,'ENABLED',1,0,?,?)",
                id, login, encoder.encode(PASSWORD), now, now);
        jdbc.update("INSERT INTO iam_account_role(account_id,role_id) SELECT accounts.id,roles.id FROM iam_user_account accounts CROSS JOIN iam_role_bundle roles WHERE accounts.public_id=? AND roles.code='ADMINISTRATOR'", id);
        return principal(login);
    }

    private SessionPrincipal principal(String login) {
        SessionPrincipal principal = (SessionPrincipal) users.loadUserByUsername(login);
        principal.eraseCredentials();
        return principal;
    }

    private Browser login(String login) throws Exception {
        Browser browser = new Browser();
        Csrf csrf = csrf(browser);
        String body = "username=" + enc(login) + "&password=" + enc(PASSWORD);
        HttpResponse<String> response = browser.client.send(HttpRequest.newBuilder(uri("/api/v1/auth/login"))
                .header(csrf.header(), csrf.token())
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(200);
        return browser;
    }

    private Csrf csrf(Browser browser) throws Exception {
        JsonNode body = getJson(browser, "/api/v1/auth/csrf");
        return new Csrf(body.get("headerName").asString(), body.get("token").asString());
    }

    private HttpResponse<String> get(Browser browser, String path) throws Exception {
        return browser.client.send(HttpRequest.newBuilder(uri(path)).GET().build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private JsonNode getJson(Browser browser, String path) throws Exception {
        HttpResponse<String> response = get(browser, path);
        assertThat(response.statusCode()).isEqualTo(200);
        return json.readTree(response.body());
    }

    private HttpResponse<String> postEmpty(Browser browser, String path, boolean withCsrf) throws Exception {
        HttpRequest.Builder req = HttpRequest.newBuilder(uri(path)).POST(HttpRequest.BodyPublishers.noBody());
        if (withCsrf) {
            Csrf csrf = csrf(browser);
            req.header(csrf.header(), csrf.token());
        }
        return browser.client.send(req.build(), HttpResponse.BodyHandlers.ofString());
    }

    private URI uri(String path) { return URI.create("http://127.0.0.1:" + port + path); }
    private static String enc(String value) { return URLEncoder.encode(value, StandardCharsets.UTF_8); }
    private static String shortId() { return UUID.randomUUID().toString().substring(0, 6).toUpperCase(); }

    private static final class Browser {
        final HttpClient client = HttpClient.newBuilder()
                .cookieHandler(new CookieManager(null, CookiePolicy.ACCEPT_ALL))
                .build();
    }

    private record Csrf(String header, String token) { }
    private record Fixture(SessionPrincipal ops, SessionPrincipal customerA, String customerALogin,
            String customerBLogin, UUID locationId, UUID registerId, UUID variantId) { }
}
