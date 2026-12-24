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
@Import(VnPayPaymentExternalIT.TestClockConfiguration.class)
@EnabledIfEnvironmentVariable(named = "SPRING_DATASOURCE_URL", matches = ".+")
class VnPayPaymentExternalIT {
    private static final String PASSWORD = "Correct-Horse-42";
    private static final String HASH_SECRET = "test-only-vnpay-hash-secret";
    private static final String RUN_PROVIDER_PREFIX = "%08d".formatted(
            Math.floorMod(UUID.randomUUID().getMostSignificantBits(), 100_000_000L));
    private static final Instant TEST_NOW = Instant.parse("2026-08-27T02:00:00Z");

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

    @Test
    void manualQueryDrResolvesPendingAttemptAndSameKeyReplaysWithoutDuplicateEffect() {
        Flow flow = flow("querydr-paid", 1);
        int beforeCalls = queryProvider.calls();
        queryProvider.next(PaymentQueryProvider.Outcome.CONFIRMED_PAID);

        var applied = reconciliations.reconcile(flow.operations(), flow.attempt().id(), "querydr-paid-key");
        var replay = reconciliations.reconcile(flow.operations(), flow.attempt().id(), "querydr-paid-key");

        assertThat(applied.outcome()).isEqualTo("RESOLVED_PAID");
        assertThat(replay.replayed()).isTrue();
        assertPaidCommitted(flow);
        assertThat(queryProvider.calls()).isEqualTo(beforeCalls + 1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_event WHERE action='PAYMENT_SUCCEEDED' AND resource_public_id=?",
                Integer.class, flow.attempt().id())).isOne();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM payment_reconciliation_command WHERE payment_attempt_public_id=?",
                Integer.class, flow.attempt().id())).isOne();
    }

    @Test
    void reconciliationApplyLockTimeoutReturnsSafe503AndSameKeyRetryReusesSavedEvidence() throws Exception {
        Flow flow = flow("qdr-lock", 1);
        Browser operations = new Browser();
        login(operations, flow.operations().getUsername());
        int beforeCalls = queryProvider.calls();
        queryProvider.next(PaymentQueryProvider.Outcome.CONFIRMED_PAID);
        CountDownLatch queried = new CountDownLatch(1), resume = new CountDownLatch(1);
        queryProvider.pauseNext(queried, resume);
        HttpResponse<String> first;

        try (Connection holder = dataSource.getConnection();
                PreparedStatement lock = holder.prepareStatement(
                        "UPDATE commerce_order SET entity_version=entity_version WHERE public_id=?");
                var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            holder.setAutoCommit(false);
            var request = executor.submit(() -> reconcile(operations, flow.attempt().id(), "querydr-lock-key"));
            assertThat(queried.await(10, TimeUnit.SECONDS)).isTrue();
            lock.setObject(1, flow.orderId());
            assertThat(lock.executeUpdate()).isOne();
            resume.countDown();
            first = request.get(10, TimeUnit.SECONDS);

            assertThat(first.statusCode()).isEqualTo(503);
            JsonNode problem = json.readTree(first.body());
            assertThat(problem.get("code").asString()).isEqualTo("CONCURRENCY_RETRY_REQUIRED");
            assertThat(problem.get("retryable").asBoolean()).isTrue();
            assertThat(problem.get("reuseSameIdempotencyKey").asBoolean()).isTrue();
            assertThat(first.headers().firstValue("Retry-After")).isEmpty();
            assertThat(first.body()).doesNotContain("SQLServer", "Hibernate", "JDBC", "1222");
            assertThat(jdbc.queryForObject(
                    "SELECT status FROM payment_reconciliation_command WHERE payment_attempt_public_id=?",
                    String.class, flow.attempt().id())).isEqualTo("EVIDENCE_RECORDED");
            holder.rollback();
        }

        assertPending(flow);
        HttpResponse<String> retried = reconcile(operations, flow.attempt().id(), "querydr-lock-key");
        assertThat(retried.statusCode()).isEqualTo(200);
        assertThat(json.readTree(retried.body()).get("outcome").asString()).isEqualTo("RESOLVED_PAID");
        assertThat(queryProvider.calls()).isEqualTo(beforeCalls + 1);
        assertPaidCommitted(flow);
    }

    @Test
    void abandonedQueryDrClosesItsKeyWithoutAnotherProviderCall() {
        Flow flow = flow("querydr-abandoned", 1);
        String abandonedKey = "querydr-abandoned-key";
        jdbc.update("""
                INSERT INTO payment_reconciliation_command(public_id,payment_attempt_public_id,
                    actor_account_public_id,idempotency_key,provider_request_id,status,created_at)
                VALUES (?,?,?,?,?,'QUERYING',?)
                """, UUID.randomUUID(), flow.attempt().id(), flow.operations().publicId(), abandonedKey,
                UUID.randomUUID().toString().replace("-", ""), Timestamp.from(clock.instant().minusSeconds(121)));
        int beforeCalls = queryProvider.calls();

        assertThatThrownBy(() -> reconciliations.reconcile(flow.operations(), flow.attempt().id(), abandonedKey))
                .isInstanceOf(PaymentProviderUnavailableException.class);
        assertThat(jdbc.queryForObject("""
                SELECT status FROM payment_reconciliation_command
                WHERE payment_attempt_public_id=? AND idempotency_key=? AND resolved_at IS NOT NULL
                """, String.class, flow.attempt().id(), abandonedKey)).isEqualTo("PROVIDER_UNAVAILABLE");
        assertThatThrownBy(() -> reconciliations.reconcile(flow.operations(), flow.attempt().id(), abandonedKey))
                .isInstanceOf(PaymentProviderUnavailableException.class);
        assertThat(queryProvider.calls()).isEqualTo(beforeCalls);
        assertPending(flow);

        queryProvider.next(PaymentQueryProvider.Outcome.CONFIRMED_PAID);
        assertThat(reconciliations.reconcile(flow.operations(), flow.attempt().id(), "querydr-new-key").outcome())
                .isEqualTo("RESOLVED_PAID");
        assertThat(queryProvider.calls()).isEqualTo(beforeCalls + 1);
        assertPaidCommitted(flow);
    }

    @Test
    void manualQueryDrAppliesDefinitiveFailureWithoutCreatingAnotherAttempt() {
        Flow flow = flow("querydr-failed", 2);
        int attemptsBefore = jdbc.queryForObject("SELECT COUNT(*) FROM payment_attempt", Integer.class);
        queryProvider.next(PaymentQueryProvider.Outcome.CONFIRMED_FAILED);

        var result = reconciliations.reconcile(flow.operations(), flow.attempt().id(), "querydr-failed-key");

        assertThat(result.outcome()).isEqualTo("RESOLVED_FAILED");
        assertThat(payments.readOwn(flow.customer(), flow.attempt().id()).status()).isEqualTo("FAILED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM payment_attempt", Integer.class)).isEqualTo(attemptsBefore);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_event WHERE action='PAYMENT_FAILED' AND resource_public_id=?",
                Integer.class, flow.attempt().id())).isOne();
    }

    @Test
    void manualQueryDrEnforcesPermissionAndExactLocationScopeBeforeCallingProvider() {
        Flow flow = flow("querydr-scope", 2);
        int beforeCalls = queryProvider.calls();

        assertThatThrownBy(() -> reconciliations.reconcile(flow.customer(), flow.attempt().id(), "querydr-customer"))
                .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);

        SessionPrincipal admin = bootstrapAdmin();
        String foreignLogin = "querydr-foreign-ops-" + UUID.randomUUID() + "@example.com";
        UUID foreignId = identities.createAccount(admin, foreignLogin, PASSWORD, RoleCode.OPERATIONS);
        UUID foreignBranch = scopes.createBranch(admin, "QDR-FOREIGN-" + shortId(), "Foreign branch");
        UUID foreignLocation = scopes.createLocation(admin, foreignBranch, "QDR-FOREIGN-" + shortId(), "Foreign floor");
        scopes.setAssignment(admin, foreignId, foreignBranch, foreignLocation, true);

        assertThatThrownBy(() -> reconciliations.reconcile(
                principal(foreignLogin), flow.attempt().id(), "querydr-foreign"))
                .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
        assertThat(queryProvider.calls()).isEqualTo(beforeCalls);
    }

    @Test
    void unresolvedOutageMismatchAndChangedTargetNeverCreateAnotherAttemptOrMutatePayment() {
        Flow unresolved = flow("querydr-unresolved", 2);
        int originalAttempts = jdbc.queryForObject("SELECT COUNT(*) FROM payment_attempt", Integer.class);
        queryProvider.next(PaymentQueryProvider.Outcome.UNRESOLVED);
        var result = reconciliations.reconcile(unresolved.operations(), unresolved.attempt().id(), "querydr-unresolved-key");
        assertThat(result.outcome()).isEqualTo("STILL_UNRESOLVED");
        assertPending(unresolved);

        Flow outage = flow("querydr-outage", 2);
        int beforeCalls = queryProvider.calls();
        queryProvider.failNext(new PaymentProviderUnavailableException("private timeout"));
        assertThatThrownBy(() -> reconciliations.reconcile(outage.operations(), outage.attempt().id(), "querydr-outage-key"))
                .isInstanceOf(PaymentProviderUnavailableException.class);
        assertThat(queryProvider.calls()).isEqualTo(beforeCalls + 1);
        assertPending(outage);

        queryProvider.next(PaymentQueryProvider.Outcome.CONFIRMED_PAID);
        assertThat(reconciliations.reconcile(outage.operations(), outage.attempt().id(), "querydr-outage-retry-key").outcome())
                .isEqualTo("RESOLVED_PAID");
        assertThat(queryProvider.calls()).isEqualTo(beforeCalls + 2);

        Flow mismatch = flow("querydr-mismatch", 2);
        queryProvider.failNext(new PaymentReconciliationResultMismatchException("Provider result mismatch"));
        assertThatThrownBy(() -> reconciliations.reconcile(
                mismatch.operations(), mismatch.attempt().id(), "querydr-mismatch-key"))
                .isInstanceOf(PaymentReconciliationResultMismatchException.class);
        assertPending(mismatch);
        assertThat(jdbc.queryForObject("SELECT status FROM payment_reconciliation_command WHERE payment_attempt_public_id=?",
                String.class, mismatch.attempt().id())).isEqualTo("MISMATCH");

        SessionPrincipal scopeAdmin = bootstrapAdmin();
        UUID outageBranch = jdbc.queryForObject("SELECT branches.public_id FROM org_branch branches JOIN org_location locations ON locations.branch_id=branches.id WHERE locations.public_id=?",
                UUID.class, outage.locationId());
        scopes.setAssignment(scopeAdmin, unresolved.operations().publicId(), outageBranch, outage.locationId(), true);
        SessionPrincipal refreshedOperations = principal(unresolved.operations().getUsername());
        assertThatThrownBy(() -> reconciliations.reconcile(
                refreshedOperations, outage.attempt().id(), "querydr-unresolved-key"))
                .isInstanceOf(BusinessConflictException.class)
                .extracting(error -> ((BusinessConflictException) error).code()).isEqualTo("IDEMPOTENCY_KEY_CONFLICT");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM payment_attempt", Integer.class)).isEqualTo(originalAttempts + 2);
    }

    @Test
    void reviewRequiredQueryDrEvidenceCannotReopenExpiredOrder() {
        Flow flow = flow("querydr-review", 2);
        clock.set(flow.expiresAt().plusSeconds(1));
        expiry.expireForVariant(flow.variantId());
        assertThat(results.apply(verified(flow, "8100099001", 125_000, "00", "00")))
                .isEqualTo(VerifiedPaymentResultService.Result.APPLIED);
        assertThat(payments.readOwn(flow.customer(), flow.attempt().id()).status()).isEqualTo("REVIEW_REQUIRED");

        queryProvider.next(PaymentQueryProvider.Outcome.CONFIRMED_PAID);
        var result = reconciliations.reconcile(flow.operations(), flow.attempt().id(), "querydr-review-key");

        assertThat(result.outcome()).isEqualTo("STILL_REVIEW_REQUIRED");
        assertThat(result.resolved()).isFalse();
        assertThat(orders.readOwn(flow.customer(), flow.orderId()).status()).isEqualTo("CANCELLED");
        assertThat(reservations.readOwn(flow.customer(), flow.reservationId()).status()).isEqualTo("EXPIRED");
    }

    @Test
    void concurrentOperatorsApplyOneVerifiedPaymentTransition() throws Exception {
        Flow flow = flow("querydr-race", 1);
        SessionPrincipal admin = bootstrapAdmin();
        String login = "querydr-race-ops-" + UUID.randomUUID() + "@example.com";
        UUID secondId = identities.createAccount(admin, login, PASSWORD, RoleCode.OPERATIONS);
        UUID branchId = jdbc.queryForObject("SELECT branches.public_id FROM org_branch branches JOIN org_location locations ON locations.branch_id=branches.id WHERE locations.public_id=?", UUID.class, flow.locationId());
        scopes.setAssignment(admin, secondId, branchId, flow.locationId(), true);
        SessionPrincipal second = principal(login);
        queryProvider.repeat(PaymentQueryProvider.Outcome.CONFIRMED_PAID, 2);
        CountDownLatch ready = new CountDownLatch(2), start = new CountDownLatch(1);

        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var first = executor.submit(() -> race(ready, start,
                    () -> reconciliations.reconcile(flow.operations(), flow.attempt().id(), "race-a")));
            var other = executor.submit(() -> race(ready, start,
                    () -> reconciliations.reconcile(second, flow.attempt().id(), "race-b")));
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            assertThat(List.of(first.get(20, TimeUnit.SECONDS), other.get(20, TimeUnit.SECONDS)))
                    .allMatch(value -> value instanceof PaymentReconciliationService.View
                            || value instanceof BusinessConflictException);
        }

        assertPaidCommitted(flow);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_event WHERE action='PAYMENT_SUCCEEDED' AND resource_public_id=?",
                Integer.class, flow.attempt().id())).isOne();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM payment_attempt WHERE public_id=? AND status='SUCCEEDED'",
                Integer.class, flow.attempt().id())).isOne();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_event WHERE action IN ('PAYMENT_RECONCILIATION_APPLIED','PAYMENT_RECONCILIATION_RECORDED') AND resource_public_id IN (SELECT public_id FROM payment_reconciliation_command WHERE payment_attempt_public_id=?)",
                Integer.class, flow.attempt().id())).isOne();
    }

    @Test
    void verifiedSuccessCommitsInventoryExactlyOnceAndPaidHoldCannotExpire() {
        Flow flow = flow("success", 2);
        var verified = verified(flow, "8100000001", 125_000, "00", "00");
        Balance before = balance(flow);

        assertThat(results.apply(verified)).isEqualTo(VerifiedPaymentResultService.Result.APPLIED);
        assertThat(results.apply(verified)).isEqualTo(VerifiedPaymentResultService.Result.ALREADY_PROCESSED);

        assertThat(payments.readOwn(flow.customer(), flow.attempt().id()).status()).isEqualTo("SUCCEEDED");
        assertThat(orders.readOwn(flow.customer(), flow.orderId()).status()).isEqualTo("PAID");
        assertThat(reservations.readOwn(flow.customer(), flow.reservationId()).status()).isEqualTo("COMMITTED");
        assertThat(balance(flow)).isEqualTo(before);
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM audit_event WHERE action = 'PAYMENT_SUCCEEDED' AND resource_public_id = ?",
                Integer.class, flow.attempt().id())).isOne();

        clock.set(flow.expiresAt().plusSeconds(1));
        expiry.expireForVariant(flow.variantId());
        assertThat(orders.readOwn(flow.customer(), flow.orderId()).status()).isEqualTo("PAID");
        assertThat(reservations.readOwn(flow.customer(), flow.reservationId()).status()).isEqualTo("COMMITTED");
        assertThatThrownBy(() -> orders.cancelOwn(flow.customer(), flow.orderId()))
                .isInstanceOf(BusinessConflictException.class);
        assertThatThrownBy(() -> payments.initiate(flow.customer(), flow.orderId(), "after-paid"))
                .isInstanceOf(BusinessConflictException.class);
    }

    @Test
    void signedMismatchesAndProviderTransactionReuseCannotPay() {
        Flow amount = flow("amount", 1);
        assertThat(results.apply(verified(amount, "8100000002", 124_999, "00", "00")))
                .isEqualTo(VerifiedPaymentResultService.Result.AMOUNT_MISMATCH);
        assertPending(amount);

        Map<String, String> invalidSignature = callback(amount, "8100000003", 125_000, "00", "00");
        invalidSignature.put("vnp_SecureHash", "00".repeat(64));
        assertThatThrownBy(() -> provider.verify(invalidSignature))
                .isInstanceOf(VnPayPaymentProvider.InvalidSignatureException.class);
        assertPending(amount);

        Map<String, String> wrongMerchant = callback(amount, "8100000004", 125_000, "00", "00");
        wrongMerchant.put("vnp_TmnCode", "WRONG");
        sign(wrongMerchant);
        assertThatThrownBy(() -> provider.verify(wrongMerchant))
                .isInstanceOf(VnPayPaymentProvider.MerchantMismatchException.class);
        assertPending(amount);

        Map<String, String> unknown = callback(amount, "8100000005", 125_000, "00", "00");
        unknown.put("vnp_TxnRef", "UNKNOWN");
        sign(unknown);
        assertThat(results.apply(provider.verify(unknown))).isEqualTo(VerifiedPaymentResultService.Result.NOT_FOUND);
        assertPending(amount);

        Flow first = flow("provider-txn-a", 1);
        Flow second = flow("provider-txn-b", 1);
        assertThat(results.apply(verified(first, "8100000099", 125_000, "00", "00")))
                .isEqualTo(VerifiedPaymentResultService.Result.APPLIED);
        assertThat(results.apply(verified(second, "8100000099", 125_000, "00", "00")))
                .isEqualTo(VerifiedPaymentResultService.Result.ALREADY_PROCESSED);
        assertPending(second);
    }

    @Test
    void failedAttemptPreservesEvidenceAndAllowsOneDeliberateRetry() {
        Flow flow = flow("retry", 1);
        assertThat(results.apply(verified(flow, "8100000006", 125_000, "24", "02")))
                .isEqualTo(VerifiedPaymentResultService.Result.APPLIED);
        assertThat(payments.readOwn(flow.customer(), flow.attempt().id()).status()).isEqualTo("FAILED");
        assertPendingOrderAndReservation(flow);

        var retry = payments.initiate(flow.customer(), flow.orderId(), "retry-key-2");
        assertThat(retry.attempt().id()).isNotEqualTo(flow.attempt().id());
        assertThat(retry.attempt().status()).isEqualTo("PENDING");
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM payment_attempt attempts JOIN payment payments ON payments.id = attempts.payment_id "
                        + "JOIN commerce_order orders ON orders.id = payments.order_id "
                        + "WHERE orders.public_id = ? AND attempts.status = 'PENDING'",
                Integer.class, flow.orderId())).isOne();
    }

    @Test
    void limitedPromotionUsageMovesReservedToRedeemedOnceAndFailedAttemptKeepsItReserved() {
        Flow paid=promotedFlow("promo-paid",2); var success=verified(paid,"8211000001",115_000,"00","00");
        assertThat(redemption(paid)).isEqualTo("RESERVED");
        assertThat(results.apply(success)).isEqualTo(VerifiedPaymentResultService.Result.APPLIED);
        assertThat(results.apply(success)).isEqualTo(VerifiedPaymentResultService.Result.ALREADY_PROCESSED);
        assertThat(redemption(paid)).isEqualTo("REDEEMED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM promotion_redemption WHERE order_public_id=?",Integer.class,paid.orderId())).isOne();

        Flow failed=promotedFlow("promo-failed",1);
        assertThat(results.apply(verified(failed,"8211000002",115_000,"24","02"))).isEqualTo(VerifiedPaymentResultService.Result.APPLIED);
        assertThat(redemption(failed)).isEqualTo("RESERVED");
    }

    @Test
    void successfulFinancialVoidDoesNotReturnConsumedPromotionCapacity() {
        Flow flow=promotedFlow("promo-void",1);
        assertThat(results.apply(verified(flow,"8211000003",115_000,"00","00"))).isEqualTo(VerifiedPaymentResultService.Result.APPLIED);
        var pickup=fulfillments.create(flow.operations(),flow.orderId());fulfillments.startPicking(flow.operations(),pickup.id());fulfillments.prepare(flow.operations(),pickup.id());
        assertThat(cancellations.cancel(flow.customer(),flow.orderId(),"promo-void").financialVoid().status()).isEqualTo("SUCCEEDED");
        assertThat(redemption(flow)).isEqualTo("REDEEMED");
    }

    @Test
    void paymentAndUnpaidCancellationRaceKeepsOrderAndPromotionLifecycleConsistent() throws Exception {
        Flow flow=promotedFlow("promo-race",1);var verified=verified(flow,"8211000004",115_000,"00","00");
        CountDownLatch ready=new CountDownLatch(2),start=new CountDownLatch(1);List<Object> outcomes;
        try(var executor=Executors.newFixedThreadPool(2)){
            var payment=executor.submit(()->race(ready,start,()->results.apply(verified)));
            var cancellation=executor.submit(()->race(ready,start,()->orders.cancelOwn(flow.customer(),flow.orderId())));
            assertThat(ready.await(10,TimeUnit.SECONDS)).isTrue();start.countDown();outcomes=List.of(payment.get(20,TimeUnit.SECONDS),cancellation.get(20,TimeUnit.SECONDS));
        } finally {start.countDown();}
        String order=orders.readOwn(flow.customer(),flow.orderId()).status(),usage=redemption(flow);
        assertThat((order.equals("PAID")&&usage.equals("REDEEMED"))||(order.equals("CANCELLED")&&usage.equals("RELEASED"))).isTrue();
        assertThat(outcomes).hasSize(2);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM promotion_redemption WHERE order_public_id=?",Integer.class,flow.orderId())).isOne();
    }

    @Test
    void selectedClaimFailureRetryAndDuplicateSuccessUseOneRedemptionAcrossRevisions() {
        VoucherFlow voucher=voucherFlow("claim-lifecycle","CLAIMABLE",null,null,10_000);
        assertThat(redemption(voucher.flow())).isEqualTo("RESERVED");
        var failed=provider.verify(signedCallback(voucher.flow().attempt().merchantTransactionReference(),Long.toUnsignedString(UUID.randomUUID().getLeastSignificantBits()),voucher.flow().facts().totalAmount(),"24","02"));
        assertThat(results.apply(failed)).isEqualTo(VerifiedPaymentResultService.Result.APPLIED);
        assertThat(redemption(voucher.flow())).isEqualTo("RESERVED");
        assertThatThrownBy(()->cartPricing.quote(voucher.flow().customer(),voucher.lines(),null,PromotionService.VoucherSelection.claim(voucher.claim())))
                .isInstanceOfAny(BusinessConflictException.class,com.shoecommerce.platform.api.InvalidRequestException.class);
        var retry=payments.initiate(voucher.flow().customer(),voucher.flow().facts().orderId(),"claim-retry").attempt();
        var success=provider.verify(signedCallback(retry.merchantTransactionReference(),Long.toUnsignedString(UUID.randomUUID().getLeastSignificantBits()),voucher.flow().facts().totalAmount(),"00","00"));
        assertThat(results.apply(success)).isEqualTo(VerifiedPaymentResultService.Result.APPLIED);
        assertThat(results.apply(success)).isEqualTo(VerifiedPaymentResultService.Result.ALREADY_PROCESSED);
        assertThat(redemption(voucher.flow())).isEqualTo("REDEEMED");
        jdbc.update("UPDATE promotion SET status='RETIRED',retired_at=? WHERE public_id=?",Timestamp.from(clock.instant()),voucher.revision());
        voucherRevision(voucher.flow().customer(),voucher.family(),2,20_000,null);
        assertThatThrownBy(()->cartPricing.quote(voucher.flow().customer(),voucher.lines(),null,PromotionService.VoucherSelection.claim(voucher.claim())))
                .isInstanceOfAny(BusinessConflictException.class,com.shoecommerce.platform.api.InvalidRequestException.class);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM promotion_redemption WHERE order_public_id=?",Integer.class,voucher.flow().facts().orderId())).isOne();
    }

    @Test
    void selectedCodeCancellationAndExpiryReleaseCapacityWithoutDeletingEvidence() {
        VoucherFlow first=voucherFlow("code-release","CODE","RELEASE-C3",1L,10_000);
        orders.cancelOwn(first.flow().customer(),first.flow().facts().orderId());
        orders.cancelOwn(first.flow().customer(),first.flow().facts().orderId());
        assertThat(redemption(first.flow())).isEqualTo("RELEASED");
        VoucherFlow second=voucherOrder(first,"code-after-cancel");
        clock.set(second.flow().attempt().expiresAt());
        expiry.expireForVariant(second.flow().facts().items().getFirst().variantId());
        expiry.expireForVariant(second.flow().facts().items().getFirst().variantId());
        assertThat(redemption(second.flow())).isEqualTo("RELEASED");
        VoucherFlow third=voucherOrder(first,"code-after-expiry");
        assertThat(redemption(third.flow())).isEqualTo("RESERVED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM promotion_redemption WHERE promotion_revision_public_id=?",Integer.class,first.revision())).isEqualTo(3);
    }

    @Test
    void expiredCallbackReleasesClaimAndReplayIsSafe() {
        assertExpiredCallbackReleasesVoucher("CLAIMABLE", null);
    }

    @Test
    void expiredCallbackReleasesLimitedCodeAndReplayIsSafe() {
        assertExpiredCallbackReleasesVoucher("CODE", "LATE-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(java.util.Locale.ROOT));
    }

    private void assertExpiredCallbackReleasesVoucher(String mode, String code) {
        VoucherFlow voucher = voucherFlow("late-" + mode, mode, code, 1L, 10_000);
        CartFlow flow = voucher.flow();
        UUID orderId = flow.facts().orderId();
        var before = cartBalances(flow);
        var callback = cartSuccess(flow);
        assertCartState(flow, "PENDING_PAYMENT", "ADOPTED");
        assertThat(payments.readOwn(flow.customer(), flow.attempt().id()).status()).isEqualTo("PENDING");
        assertThat(redemption(flow)).isEqualTo("RESERVED");

        // Callback, not the normal expiry service, must discover the expired hold.
        clock.set(flow.attempt().expiresAt().plusSeconds(1));
        assertThat(results.apply(callback)).isEqualTo(VerifiedPaymentResultService.Result.APPLIED);
        assertCartState(flow, "CANCELLED", "EXPIRED");
        assertThat(cartBalances(flow)).isEqualTo(before.stream()
                .map(balance -> new Balance(balance.onHand(), 0, balance.onHand())).toList());
        assertThat(payments.readOwn(flow.customer(), flow.attempt().id()).status()).isEqualTo("REVIEW_REQUIRED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_event WHERE action='PAYMENT_REVIEW_REQUIRED' AND resource_public_id=?",
                Integer.class, flow.attempt().id())).isOne();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM inventory_stock_movement WHERE order_public_id=?", Integer.class, orderId)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM payment_void_operation WHERE order_public_id=?", Integer.class, orderId)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM payment WHERE order_id=(SELECT id FROM commerce_order WHERE public_id=?)",
                Integer.class, orderId)).isOne();
        var attemptEvidence = jdbc.queryForMap("SELECT * FROM payment_attempt WHERE public_id=?", flow.attempt().id());
        var usageEvidence = jdbc.queryForMap("SELECT * FROM promotion_redemption WHERE order_public_id=?", orderId);
        var orderEvidence = orders.readOwn(flow.customer(), orderId);

        assertThat(results.apply(callback)).isEqualTo(VerifiedPaymentResultService.Result.ALREADY_PROCESSED);
        expiry.expireForVariant(voucher.lines().getFirst().variantId());
        assertThat(orders.readOwn(flow.customer(), orderId)).isEqualTo(orderEvidence);
        assertCartState(flow, "CANCELLED", "EXPIRED");
        assertThat(cartBalances(flow)).isEqualTo(before.stream()
                .map(balance -> new Balance(balance.onHand(), 0, balance.onHand())).toList());
        assertThat(jdbc.queryForMap("SELECT * FROM payment_attempt WHERE public_id=?", flow.attempt().id())).isEqualTo(attemptEvidence);
        assertThat(jdbc.queryForMap("SELECT * FROM promotion_redemption WHERE order_public_id=?", orderId)).isEqualTo(usageEvidence);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_event WHERE action='PAYMENT_REVIEW_REQUIRED' AND resource_public_id=?",
                Integer.class, flow.attempt().id())).isOne();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM inventory_stock_movement WHERE order_public_id=?", Integer.class, orderId)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM payment_void_operation WHERE order_public_id=?", Integer.class, orderId)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM payment_attempt WHERE payment_id=(SELECT id FROM payment WHERE order_id=(SELECT id FROM commerce_order WHERE public_id=?))",
                Integer.class, orderId)).isOne();
        assertThat(redemption(flow)).isEqualTo("RELEASED");
        assertThat(usageEvidence.get("released_at")).isNotNull();

        VoucherFlow reused = voucherOrder(voucher, "callback-expiry-reuse-" + mode);
        assertThat(redemption(reused.flow())).isEqualTo("RESERVED");
        var success = cartSuccess(reused.flow());
        assertThat(results.apply(success)).isEqualTo(VerifiedPaymentResultService.Result.APPLIED);
        assertThat(results.apply(success)).isEqualTo(VerifiedPaymentResultService.Result.ALREADY_PROCESSED);
        assertCartState(reused.flow(), "PAID", "COMMITTED");
        assertThat(redemption(reused.flow())).isEqualTo("REDEEMED");
        assertThat(redemption(flow)).isEqualTo("RELEASED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM promotion_redemption WHERE promotion_revision_public_id=?",
                Integer.class, voucher.revision())).isEqualTo(2);
    }

    @Test
    void unlimitedSelectedCodePaysWithoutCreatingRedemption() {
        VoucherFlow voucher=voucherFlow("code-unlimited","CODE","UNLIMITED-C3",null,10_000);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM promotion_redemption WHERE order_public_id=?",Integer.class,voucher.flow().facts().orderId())).isZero();
        assertThat(results.apply(cartSuccess(voucher.flow()))).isEqualTo(VerifiedPaymentResultService.Result.APPLIED);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM promotion_redemption WHERE order_public_id=?",Integer.class,voucher.flow().facts().orderId())).isZero();
    }

    @Test
    void selectedClaimPaymentAndCancellationRaceEndsInOneCoherentState() throws Exception {
        VoucherFlow voucher=voucherFlow("claim-pay-cancel","CLAIMABLE",null,null,10_000);var success=cartSuccess(voucher.flow());
        CountDownLatch ready=new CountDownLatch(2),start=new CountDownLatch(1);List<Object> outcomes;
        try(var executor=Executors.newFixedThreadPool(2)){var payment=executor.submit(()->race(ready,start,()->results.apply(success)));var cancel=executor.submit(()->race(ready,start,()->orders.cancelOwn(voucher.flow().customer(),voucher.flow().facts().orderId())));assertThat(ready.await(10,TimeUnit.SECONDS)).isTrue();start.countDown();outcomes=List.of(payment.get(20,TimeUnit.SECONDS),cancel.get(20,TimeUnit.SECONDS));}finally{start.countDown();}
        String order=orders.readOwn(voucher.flow().customer(),voucher.flow().facts().orderId()).status(),usage=redemption(voucher.flow());
        assertThat(("PAID".equals(order)&&"REDEEMED".equals(usage))||("CANCELLED".equals(order)&&"RELEASED".equals(usage))).isTrue();
        assertThat(outcomes).hasSize(2);assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM promotion_redemption WHERE order_public_id=?",Integer.class,voucher.flow().facts().orderId())).isOne();
    }

    @Test
    void claimReleaseAndNewCheckoutRaceNeverCreatesTwoConsumingRows() throws Exception {
        VoucherFlow voucher=voucherFlow("claim-release-race","CLAIMABLE",null,null,10_000);CountDownLatch ready=new CountDownLatch(2),start=new CountDownLatch(1);List<Object> outcomes;
        try(var executor=Executors.newFixedThreadPool(2)){
            var release=executor.submit(()->race(ready,start,()->orders.cancelOwn(voucher.flow().customer(),voucher.flow().facts().orderId())));
            var checkout=executor.submit(()->{ready.countDown();await(start);try{var quote=cartPricing.quote(voucher.flow().customer(),voucher.lines(),null,PromotionService.VoucherSelection.claim(voucher.claim()));return orders.checkoutCart(voucher.flow().customer(),quote.id(),voucher.lines(),"claim-release-race-b");}catch(RuntimeException rejected){return rejected;}});
            assertThat(ready.await(10,TimeUnit.SECONDS)).isTrue();start.countDown();outcomes=List.of(release.get(20,TimeUnit.SECONDS),checkout.get(20,TimeUnit.SECONDS));
        }finally{start.countDown();}
        int consuming=jdbc.queryForObject("SELECT COUNT(*) FROM promotion_redemption r JOIN promotion p ON p.public_id=r.promotion_revision_public_id WHERE p.family_public_id=? AND r.customer_account_public_id=? AND r.status IN ('RESERVED','REDEEMED')",Integer.class,voucher.family(),voucher.flow().customer().publicId());
        assertThat(consuming).isLessThanOrEqualTo(1);assertThat(outcomes).hasSize(2);
        if(consuming==0){var quote=cartPricing.quote(voucher.flow().customer(),voucher.lines(),null,PromotionService.VoucherSelection.claim(voucher.claim()));orders.checkoutCart(voucher.flow().customer(),quote.id(),voucher.lines(),"claim-after-release-race");}
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM promotion_redemption r JOIN promotion p ON p.public_id=r.promotion_revision_public_id WHERE p.family_public_id=? AND r.customer_account_public_id=? AND r.status IN ('RESERVED','REDEEMED')",Integer.class,voucher.family(),voucher.flow().customer().publicId())).isOne();
    }

    @Test
    void selectedClaimPaidVoidStaysRedeemedAndCannotBeHeldAgain() {
        VoucherFlow voucher=voucherFlow("claim-void","CLAIMABLE",null,null,10_000);
        assertThat(results.apply(cartSuccess(voucher.flow()))).isEqualTo(VerifiedPaymentResultService.Result.APPLIED);
        assertThat(cancellations.cancel(voucher.flow().customer(),voucher.flow().facts().orderId(),"claim-void").financialVoid().status()).isEqualTo("SUCCEEDED");
        assertThat(redemption(voucher.flow())).isEqualTo("REDEEMED");
        assertThatThrownBy(()->cartPricing.quote(voucher.flow().customer(),voucher.lines(),null,PromotionService.VoucherSelection.claim(voucher.claim())))
                .isInstanceOfAny(BusinessConflictException.class,com.shoecommerce.platform.api.InvalidRequestException.class);
    }

    @Test
    void selectedVoucherHistoryUsesOwnedOrderSnapshotsAfterCurrentStateMutates() {
        VoucherFlow voucher=voucherFlow("claim-history","CLAIMABLE",null,null,10_000);
        var before=orders.readOwn(voucher.flow().customer(),voucher.flow().facts().orderId()).adjustments();
        jdbc.update("UPDATE promotion SET status='INVALIDATED',invalidated_at=?,name='MUTATED' WHERE public_id=?",Timestamp.from(clock.instant()),voucher.revision());
        jdbc.update("UPDATE voucher_claim SET status='REVOKED',revoked_at=?,revoked_by_account_public_id=? WHERE public_id=?",Timestamp.from(clock.instant()),voucher.flow().customer().publicId(),voucher.claim());
        jdbc.update("UPDATE promotion_family SET is_publicly_discoverable=0 WHERE public_id=?",voucher.family());
        voucherRevision(voucher.flow().customer(),voucher.family(),2,99_000,null);
        assertThat(orders.readOwn(voucher.flow().customer(),voucher.flow().facts().orderId()).adjustments()).isEqualTo(before);
        assertThat(before).singleElement().satisfies(a->{assertThat(a.revisionId()).isEqualTo(voucher.revision());assertThat(a.acquisitionMode()).isEqualTo("CLAIMABLE");assertThat(a.claimId()).isEqualTo(voucher.claim());assertThat(a.maskedCode()).isNull();});
        assertThatThrownBy(()->orders.readOwn(principal(voucher.otherLogin()),voucher.flow().facts().orderId())).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
    }

    @Test
    void browserReturnIsNavigationOnlyAndIpnIsPublicButCryptographicallyAuthenticated() throws Exception {
        Pending pending = pending("http", 1);
        Browser owner = new Browser();
        Browser other = new Browser();
        login(owner, pending.customerLogin());
        login(other, pending.otherLogin());

        HttpResponse<String> missingCsrf = owner.client.send(HttpRequest.newBuilder(
                uri("/api/v1/orders/" + pending.order().id() + "/payments"))
                .header("Idempotency-Key", "http-payment")
                .POST(HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.ofString());
        assertThat(missingCsrf.statusCode()).isEqualTo(403);

        HttpResponse<String> forbidden = initiate(other, pending.order().id(), "other-payment");
        assertThat(forbidden.statusCode()).isEqualTo(403);
        HttpResponse<String> created = initiate(owner, pending.order().id(), "http-payment");
        assertThat(created.statusCode()).isEqualTo(201);
        JsonNode body = json.readTree(created.body());
        UUID attemptId = UUID.fromString(body.get("attempt").get("id").asString());
        String reference = body.get("attempt").get("merchantTransactionReference").asString();
        assertThat(body.get("paymentUrl").asString()).startsWith("https://sandbox.vnpayment.vn/");

        HttpResponse<String> forgedReturn = owner.client.send(HttpRequest.newBuilder(uri(
                "/api/v1/payments/vnpay/return?vnp_TxnRef=" + reference
                        + "&vnp_ResponseCode=00&vnp_TransactionStatus=00")).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(forgedReturn.statusCode()).isEqualTo(303);
        assertThat(orders.readOwn(pending.customer(), pending.order().id()).status()).isEqualTo("PENDING_PAYMENT");

        Map<String, String> invalid = callback(reference, "8100000007", 125_000, "00", "00");
        invalid.put("vnp_SecureHash", "00".repeat(64));
        HttpResponse<String> badIpn = getPublic("/api/v1/payments/vnpay/ipn?" + query(invalid));
        assertThat(badIpn.body()).contains("\"RspCode\":\"97\"");
        assertThat(orders.readOwn(pending.customer(), pending.order().id()).status()).isEqualTo("PENDING_PAYMENT");

        Map<String, String> valid = callback(reference, "8100000007", 125_000, "00", "00");
        sign(valid);
        HttpResponse<String> applied = getPublic("/api/v1/payments/vnpay/ipn?" + query(valid));
        assertThat(applied.statusCode()).isEqualTo(200);
        assertThat(applied.body()).contains("\"RspCode\":\"00\"");
        assertThat(payments.readOwn(pending.customer(), attemptId).status()).isEqualTo("SUCCEEDED");
        assertThat(orders.readOwn(pending.customer(), pending.order().id()).status()).isEqualTo("PAID");
    }

    @Test
    void realSqlPaymentWinsExpiryRace() throws Exception {
        Flow flow = flow("payment-wins", 1);
        var verified = verified(flow, "8100000008", 125_000, "00", "00");
        CountDownLatch applied = new CountDownLatch(1);
        CountDownLatch commit = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var payment = executor.submit(() -> transactions.execute(status -> {
                var outcome = results.apply(verified);
                applied.countDown();
                await(commit);
                return outcome;
            }));
            assertThat(applied.await(10, TimeUnit.SECONDS)).isTrue();
            clock.set(flow.expiresAt());
            var expirer = executor.submit(() -> expiry.expireForVariant(flow.variantId()));
            commit.countDown();
            assertThat(payment.get(15, TimeUnit.SECONDS)).isEqualTo(VerifiedPaymentResultService.Result.APPLIED);
            expirer.get(15, TimeUnit.SECONDS);
        }
        assertPaidCommitted(flow);
    }

    @Test
    void realSqlExpiryWinsAndLateVerifiedSuccessRequiresReview() throws Exception {
        Flow flow = flow("expiry-wins", 1);
        var verified = verified(flow, "8100000009", 125_000, "00", "00");
        clock.set(flow.expiresAt());
        CountDownLatch expired = new CountDownLatch(1);
        CountDownLatch commit = new CountDownLatch(1);
        CountDownLatch paymentStarted = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var expirer = executor.submit(() -> transactions.executeWithoutResult(status -> {
                var order = orderRepository.findLockedByPublicId(flow.orderId()).orElseThrow();
                payments.expirePendingForOrder(flow.orderId(), clock.instant());
                reservations.expireAdoptedForOrder(flow.reservationId(), clock.instant());
                order.expire(clock.instant());
                expired.countDown();
                await(commit);
            }));
            assertThat(expired.await(10, TimeUnit.SECONDS)).isTrue();
            var payment = executor.submit(() -> {
                paymentStarted.countDown();
                return results.apply(verified);
            });
            assertThat(paymentStarted.await(10, TimeUnit.SECONDS)).isTrue();
            commit.countDown();
            expirer.get(15, TimeUnit.SECONDS);
            assertThat(payment.get(15, TimeUnit.SECONDS)).isEqualTo(VerifiedPaymentResultService.Result.APPLIED);
        }

        assertThat(orders.readOwn(flow.customer(), flow.orderId()).status()).isEqualTo("CANCELLED");
        assertThat(reservations.readOwn(flow.customer(), flow.reservationId()).status()).isEqualTo("EXPIRED");
        assertThat(payments.readOwn(flow.customer(), flow.attempt().id()).status()).isEqualTo("REVIEW_REQUIRED");
        assertThat(balance(flow)).isEqualTo(new Balance(1, 0, 1));
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM commerce_order orders JOIN inventory_reservation reservations "
                        + "ON reservations.public_id = orders.reservation_public_id "
                        + "WHERE orders.public_id = ? AND orders.status = 'PAID' AND reservations.status = 'EXPIRED'",
                Integer.class, flow.orderId())).isZero();
    }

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

    private UUID receivedRefundReturn(CartFlow cart, CustomerOrder.ItemFacts item, String key) {
        return receivedRefundReturn(cart, item, item.quantity(), key);
    }

    private UUID receivedRefundReturn(CartFlow cart, CustomerOrder.ItemFacts item, long quantity, String key) {
        return receivedRefundReturn(cart, List.of(new ReturnRequestService.Line(item.orderItemId(), quantity, null)), key);
    }

    private UUID receivedRefundReturn(CartFlow cart, List<ReturnRequestService.Line> items, String key) {
        UUID orderId = cart.facts().orderId();
        UUID returnId = returns.create(cart.customer(), orderId, "create-" + key, new ReturnRequestService.Create(
                ReturnRequestService.Kind.REFUND_RETURN, "Return inspection", items)).returnId();
        returns.approveRefundReturn(cart.operations(), orderId, returnId, "approve-" + key);
        returns.receiveRefundReturn(cart.operations(), orderId, returnId, "receive-" + key);
        return returnId;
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

    private Browser loggedIn(SessionPrincipal actor) throws Exception {
        Browser browser = new Browser();
        login(browser, actor.getUsername());
        return browser;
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

    private HttpResponse<String> postReturn(Browser browser, String path, String key, String body) throws Exception {
        Csrf token = csrf(browser);
        var request = HttpRequest.newBuilder(uri(path)).header(token.header(), token.token());
        if (key != null) request.header("Idempotency-Key", key);
        if (body != null) request.header("Content-Type", "application/json");
        return browser.client.send(request.POST(body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body))
                .build(), HttpResponse.BodyHandlers.ofString());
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

    @Test
    void refundOperationIsHiddenFromVoidReadsAndConflictsWithVoidReplay() {
        Flow flow = paidFlow("return-replay", 1);
        var pickup = fulfillments.create(flow.operations(), flow.orderId());
        fulfillments.startPicking(flow.operations(), pickup.id());
        fulfillments.prepare(flow.operations(), pickup.id());
        fulfillments.handover(flow.operations(), pickup.id(), "refund-replay-handover");
        var facts = transactions.execute(status -> orderRepository.findLockedByPublicId(flow.orderId())
                .orElseThrow().paymentFacts());
        var cart = new CartFlow(flow.customer(), flow.operations(), facts, flow.attempt());
        UUID requestId = receivedRefundReturn(cart, facts.items().getFirst(), 1, "refund-replay");
        UUID reversalId = UUID.randomUUID();
        String key = "refund-reversal-key";

        // Seed a refund before the submission workflow exists.
        assertThat(jdbc.update("""
                INSERT INTO payment_void_operation(public_id, payment_id, order_public_id, actor_account_public_id,
                    idempotency_key, requested_amount, currency, status, created_at, operation_kind, return_request_public_id)
                SELECT ?, p.id, o.public_id, ?, ?, 1, 'VND', 'PROCESSING', SYSUTCDATETIME(), 'REFUND', ?
                FROM payment p JOIN commerce_order o ON o.id = p.order_id WHERE o.public_id = ?
                """, reversalId, flow.operations().publicId(), key, requestId, flow.orderId())).isOne();
        assertThat(jdbc.update("""
                INSERT INTO payment_void_attempt(public_id, void_operation_id, generation, actor_account_public_id,
                    idempotency_key, merchant_request_reference, amount, status, created_at, calculation_version, transaction_type)
                SELECT NEWID(), id, 1, actor_account_public_id, idempotency_key,
                    REPLACE(CONVERT(VARCHAR(36), NEWID()), '-', ''), requested_amount, 'CREATED', SYSUTCDATETIME(), 'SNAPSHOT_V2', '03'
                FROM payment_void_operation WHERE public_id = ?
                """, reversalId)).isOne();

        assertThat(voids.findByOrder(flow.orderId())).isNull();
        assertThat(voids.findByOrders(List.of(flow.orderId()))).isEmpty();
        assertThat(voids.replay(flow.operations(), flow.orderId(), "unused-key")).isNull();
        assertThatThrownBy(() -> voids.replay(flow.operations(), flow.orderId(), key))
                .isInstanceOfSatisfying(BusinessConflictException.class,
                        error -> assertThat(error.code()).isEqualTo("IDEMPOTENCY_KEY_CONFLICT"));
        assertThatThrownBy(() -> voids.retryReplay(flow.operations(), flow.orderId(), key))
                .isInstanceOfSatisfying(BusinessConflictException.class,
                        error -> assertThat(error.code()).isEqualTo("IDEMPOTENCY_KEY_CONFLICT"));
        for (boolean retry : List.of(false, true)) {
            voids.requireMatchingReplayOrder(flow.operations(), flow.orderId(), "unused-key", retry);
            assertThatThrownBy(() -> voids.requireMatchingReplayOrder(flow.operations(), flow.orderId(), key, retry))
                    .isInstanceOfSatisfying(BusinessConflictException.class,
                            error -> assertThat(error.code()).isEqualTo("IDEMPOTENCY_KEY_CONFLICT"));
        }

        UUID voidId = UUID.randomUUID();
        String voidKey = "void-reversal-key";
        assertThat(jdbc.update("""
                INSERT INTO payment_void_operation(public_id, payment_id, order_public_id, actor_account_public_id,
                    idempotency_key, requested_amount, currency, status, created_at)
                SELECT ?, payment_id, order_public_id, actor_account_public_id, ?, requested_amount,
                    currency, status, created_at
                FROM payment_void_operation WHERE public_id = ?
                """, voidId, voidKey, reversalId)).isOne();
        assertThat(jdbc.update("""
                INSERT INTO payment_void_attempt(public_id, void_operation_id, generation, actor_account_public_id,
                    idempotency_key, merchant_request_reference, amount, status, created_at)
                SELECT NEWID(), id, 1, actor_account_public_id, idempotency_key,
                    REPLACE(CONVERT(VARCHAR(36), NEWID()), '-', ''), requested_amount, 'CREATED', SYSUTCDATETIME()
                FROM payment_void_operation WHERE public_id = ?
                """, voidId)).isOne();
        assertThat(voids.findByOrder(flow.orderId()).id()).isEqualTo(voidId);
        assertThat(voids.findByOrders(List.of(flow.orderId())).get(flow.orderId()).id()).isEqualTo(voidId);
        UUID otherOrder = UUID.randomUUID();
        for (boolean retry : List.of(false, true)) {
            voids.requireMatchingReplayOrder(flow.operations(), flow.orderId(), voidKey, retry);
            assertThatThrownBy(() -> voids.requireMatchingReplayOrder(flow.operations(), otherOrder, voidKey, retry))
                    .isInstanceOfSatisfying(BusinessConflictException.class,
                            error -> assertThat(error.code()).isEqualTo("IDEMPOTENCY_KEY_CONFLICT"));
        }
    }

    @Test
    void postHandoverCancellationWithNewKeyIsRejectedWithoutMutation() {
        Flow flow = paidFlow("late", 1);
        var pickup = fulfillments.create(flow.operations(), flow.orderId());
        fulfillments.startPicking(flow.operations(), pickup.id());
        fulfillments.prepare(flow.operations(), pickup.id());
        assertThat(fulfillments.handover(flow.operations(), pickup.id(), "post-handover-key").status())
                .isEqualTo("HANDED_OVER");

        String orderBefore = orders.readOwn(flow.customer(), flow.orderId()).status();
        String fulfillmentBefore = fulfillmentStatus(flow);
        String reservationBefore = reservations.readOwn(flow.customer(), flow.reservationId()).status();
        String captureBefore = payments.readOwn(flow.customer(), flow.attempt().id()).status();
        Balance balanceBefore = balance(flow);
        int movementsBefore = movementTotal(flow);
        int handoversBefore = movementCount(flow, "PICKUP_HANDOVER");
        int restoresBefore = movementCount(flow, "CANCELLATION_RESTORE");
        int voidsBefore = voidCount(flow);
        int voidAttemptsBefore = voidAttemptCount(flow);
        int providerCallsBefore = voidProvider.calls();

        assertThatThrownBy(() -> cancellations.cancel(flow.customer(), flow.orderId(), "new-post-handover-cancel-key"))
                .isInstanceOfSatisfying(BusinessConflictException.class,
                        conflict -> assertThat(conflict.code()).isEqualTo("FULFILLMENT_ALREADY_ISSUED"));

        assertThat(orders.readOwn(flow.customer(), flow.orderId()).status()).isEqualTo(orderBefore);
        assertThat(fulfillmentStatus(flow)).isEqualTo(fulfillmentBefore).isEqualTo("HANDED_OVER");
        assertThat(reservations.readOwn(flow.customer(), flow.reservationId()).status())
                .isEqualTo(reservationBefore).isEqualTo("CONSUMED");
        assertThat(payments.readOwn(flow.customer(), flow.attempt().id()).status()).isEqualTo(captureBefore).isEqualTo("SUCCEEDED");
        assertThat(balance(flow)).isEqualTo(balanceBefore);
        assertThat(movementTotal(flow)).isEqualTo(movementsBefore);
        assertThat(movementCount(flow, "PICKUP_HANDOVER")).isEqualTo(handoversBefore).isOne();
        assertThat(movementCount(flow, "CANCELLATION_RESTORE")).isEqualTo(restoresBefore).isZero();
        assertThat(voidCount(flow)).isEqualTo(voidsBefore).isZero();
        assertThat(voidAttemptCount(flow)).isEqualTo(voidAttemptsBefore).isZero();
        assertThat(voidProvider.calls()).isEqualTo(providerCallsBefore);
    }

    @Test
    void confirmedCancellationRestoresOnlyReservedAndReplaysWithoutProviderCall() {
        Flow flow = paidFlow("cancel", 1);
        var pickup = fulfillments.create(flow.operations(), flow.orderId());
        fulfillments.startPicking(flow.operations(), pickup.id());
        fulfillments.prepare(flow.operations(), pickup.id());
        int beforeCalls = voidProvider.calls();

        var cancelled = cancellations.cancel(flow.customer(), flow.orderId(), "cancel-key");
        var replay = cancellations.cancel(flow.customer(), flow.orderId(), "cancel-key");

        assertThat(cancelled.financialVoid().status()).isEqualTo("SUCCEEDED");
        assertThat(replay.financialVoid().id()).isEqualTo(cancelled.financialVoid().id());
        assertThat(returnEvents(flow.orderId(), cancelled.financialVoid().id())).containsExactly("REFUND_COMPLETED");
        assertThat(voidProvider.calls()).isEqualTo(beforeCalls + 1);
        assertThat(balance(flow)).isEqualTo(new Balance(1, 0, 1));
        assertThat(reservations.readOwn(flow.customer(), flow.reservationId()).status()).isEqualTo("CANCELLED_RESTORED");
        assertThat(movementCount(flow, "CANCELLATION_RESTORE")).isOne();
        assertThat(movementCount(flow, "PICKUP_HANDOVER")).isZero();
        assertThatThrownBy(() -> fulfillments.handover(flow.operations(), pickup.id(), "late-handover"))
                .isInstanceOf(BusinessConflictException.class);
    }

    @Test
    void cancellationReplaysSavedVoidResultAfterLocalApplicationRollsBack() {
        Flow flow = paidFlow("void-evidence", 1);
        int beforeCalls = voidProvider.calls();
        String key = "void-evidence-key";
        voidProvider.next(VoidProvider.Outcome.SUCCEEDED);
        jdbc.execute("""
                CREATE TRIGGER TR_void_evidence_apply_failure ON payment_void_allocation AFTER UPDATE AS
                BEGIN
                    IF EXISTS (SELECT 1 FROM inserted WHERE status='SUCCEEDED')
                        THROW 51000, 'Controlled void application failure', 1;
                END
                """);
        try {
            assertThatThrownBy(() -> cancellations.cancel(flow.customer(), flow.orderId(), key))
                    .hasStackTraceContaining("Controlled void application failure");
            assertThat(voidProvider.calls()).isEqualTo(beforeCalls + 1);
            assertThat(jdbc.queryForObject("""
                    SELECT a.provider_outcome FROM payment_void_attempt a
                    JOIN payment_void_operation o ON o.id = a.void_operation_id
                    WHERE o.order_public_id=? AND o.status='PROCESSING' AND a.status='CREATED'
                    """, String.class, flow.orderId())).isEqualTo("SUCCEEDED");
            assertThat(allocationStatus(flow, 1)).isEqualTo("ACTIVE");
        } finally {
            jdbc.execute("DROP TRIGGER TR_void_evidence_apply_failure");
        }

        assertThat(cancellations.cancel(flow.customer(), flow.orderId(), key).financialVoid().status())
                .isEqualTo("SUCCEEDED");
        assertThat(voidProvider.calls()).isEqualTo(beforeCalls + 1);
        assertThat(allocationStatus(flow, 1)).isEqualTo("SUCCEEDED");
        assertThat(movementCount(flow, "CANCELLATION_RESTORE")).isOne();
    }

    @Test
    void reversalPreflightFailureDoesNotReserveCapacityOrConsumeCommandKey() {
        Flow flow = paidFlow("preflight", 1);
        int calls = voidProvider.calls();
        voidProvider.failNextPreflight();
        assertThatThrownBy(() -> cancellations.cancel(flow.customer(), flow.orderId(), "preflight-cancel"))
                .isInstanceOfSatisfying(BusinessConflictException.class,
                        error -> assertThat(error.code()).isEqualTo("VNPAY_CONFIG_MISSING"));
        assertThat(voidProvider.calls()).isEqualTo(calls);
        assertThat(voidCount(flow)).isZero();
        assertThat(movementCount(flow, "CANCELLATION_RESTORE")).isZero();

        voidProvider.next(VoidProvider.Outcome.DEFINITIVE_FAILED);
        assertThat(cancellations.cancel(flow.customer(), flow.orderId(), "preflight-cancel").financialVoid().status())
                .isEqualTo("FAILED_RETRYABLE");
        voidProvider.failNextPreflight();
        assertThatThrownBy(() -> cancellations.retry(flow.customer(), flow.orderId(), "preflight-retry"))
                .isInstanceOfSatisfying(BusinessConflictException.class,
                        error -> assertThat(error.code()).isEqualTo("VNPAY_CONFIG_MISSING"));
        assertThat(voidProvider.calls()).isEqualTo(calls + 1);
        assertThat(voidAttemptCount(flow)).isOne();
        assertThat(allocationStatus(flow, 1)).isEqualTo("RELEASED");

        var retry = cancellations.retry(flow.customer(), flow.orderId(), "preflight-retry");
        assertThat(retry.status()).isEqualTo("SUCCEEDED");
        assertThat(retry.generation()).isEqualTo(2);
        assertThat(voidProvider.calls()).isEqualTo(calls + 2);
    }

    @Test
    void unknownRetainsCapacityAndDefinitiveFailureReleasesOnceForDeliberateRetry() {
        Flow unknown = paidFlow("void-unknown", 1);
        voidProvider.next(VoidProvider.Outcome.UNKNOWN);
        var unknownResult = cancellations.cancel(unknown.customer(), unknown.orderId(), "unknown-key");
        assertThat(unknownResult.financialVoid().status()).isEqualTo("UNKNOWN");
        assertThat(returnEvents(unknown.orderId(), unknownResult.financialVoid().id())).isEmpty();
        assertThat(allocationStatus(unknown, 1)).isEqualTo("ACTIVE");
        assertThatThrownBy(() -> cancellations.retry(unknown.customer(), unknown.orderId(), "unknown-retry"))
                .isInstanceOf(BusinessConflictException.class).hasMessageContaining("unknown");

        Flow failed = paidFlow("void-failed", 1);
        voidProvider.next(VoidProvider.Outcome.DEFINITIVE_FAILED);
        var failedResult = cancellations.cancel(failed.customer(), failed.orderId(), "failed-key");
        assertThat(failedResult.financialVoid().status()).isEqualTo("FAILED_RETRYABLE");
        assertThat(returnEvents(failed.orderId(), failedResult.financialVoid().id())).isEmpty();
        assertThat(allocationStatus(failed, 1)).isEqualTo("RELEASED");
        voidProvider.next(VoidProvider.Outcome.SUCCEEDED);
        var retried = cancellations.retry(failed.customer(), failed.orderId(), "retry-key");
        var retryReplay = cancellations.retry(failed.customer(), failed.orderId(), "retry-key");
        assertThat(retried.generation()).isEqualTo(2);
        assertThat(retried.status()).isEqualTo("SUCCEEDED");
        assertThat(retryReplay.attemptId()).isEqualTo(retried.attemptId());
        assertThat(allocationStatus(failed, 2)).isEqualTo("SUCCEEDED");
        assertThat(returnEvents(failed.orderId(), retried.id())).containsExactly("REFUND_COMPLETED");
        assertThat(movementCount(failed, "CANCELLATION_RESTORE")).isOne();
    }

    @Test
    void realSqlHandoverAndCancellationEachWinOneForcedOrdering() throws Exception {
        Flow handoverWins = paidFlow("race-handover", 1);
        var firstPickup = fulfillments.create(handoverWins.operations(), handoverWins.orderId());
        fulfillments.startPicking(handoverWins.operations(), firstPickup.id());
        fulfillments.prepare(handoverWins.operations(), firstPickup.id());
        CountDownLatch handedOver = new CountDownLatch(1);
        CountDownLatch allowHandoverCommit = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var winner = executor.submit(() -> {
                clock.pauseNextRead(handedOver, allowHandoverCommit);
                return fulfillments.handover(handoverWins.operations(), firstPickup.id(), "race-handover-key");
            });
            assertThat(handedOver.await(10, TimeUnit.SECONDS)).isTrue();
            var loser = executor.submit(() -> cancellations.cancel(handoverWins.customer(), handoverWins.orderId(), "race-cancel-key"));
            allowHandoverCommit.countDown();
            assertThat(winner.get(15, TimeUnit.SECONDS).status()).isEqualTo("HANDED_OVER");
            assertThatThrownBy(() -> loser.get(15, TimeUnit.SECONDS)).hasCauseInstanceOf(BusinessConflictException.class);
        }
        assertThat(balance(handoverWins)).isEqualTo(new Balance(0, 0, 0));
        assertThat(movementCount(handoverWins, "PICKUP_HANDOVER")).isOne();
        assertThat(movementCount(handoverWins, "CANCELLATION_RESTORE")).isZero();
        assertThat(voidCount(handoverWins)).isZero();

        Flow cancellationWins = paidFlow("race-cancel", 1);
        var secondPickup = fulfillments.create(cancellationWins.operations(), cancellationWins.orderId());
        fulfillments.startPicking(cancellationWins.operations(), secondPickup.id());
        fulfillments.prepare(cancellationWins.operations(), secondPickup.id());
        CountDownLatch cancelled = new CountDownLatch(1);
        CountDownLatch allowCancellationCommit = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var winner = executor.submit(() -> transactions.execute(status -> {
                var result = cancellationTransactions.cancel(cancellationWins.customer(), cancellationWins.orderId(), "race-cancel-win");
                cancelled.countDown(); await(allowCancellationCommit); return result;
            }));
            assertThat(cancelled.await(10, TimeUnit.SECONDS)).isTrue();
            var loser = executor.submit(() -> fulfillments.handover(cancellationWins.operations(), secondPickup.id(), "race-handover-lose"));
            allowCancellationCommit.countDown();
            var local = winner.get(15, TimeUnit.SECONDS);
            voids.execute(local.financial());
            assertThatThrownBy(() -> loser.get(15, TimeUnit.SECONDS)).hasCauseInstanceOf(BusinessConflictException.class);
        }
        assertThat(balance(cancellationWins)).isEqualTo(new Balance(1, 0, 1));
        assertThat(movementCount(cancellationWins, "PICKUP_HANDOVER")).isZero();
        assertThat(movementCount(cancellationWins, "CANCELLATION_RESTORE")).isOne();
        assertThat(voidCount(cancellationWins)).isOne();
    }

    @Test
    void multiItemPaymentSnapshotsFullAmountAndCommitsEveryReservationExactlyOnce() {
        CartFlow cart = cartFlow("cart-paid", 3);
        var before = cartBalances(cart);
        clock.set(clock.instant().plusSeconds(1));
        catalog.setPrice(cart.operations(), cart.facts().items().getFirst().variantId(), 2_000_000);
        assertThat(cart.attempt().amount()).isEqualByComparingTo("3690000");
        assertThat(payments.initiate(cart.customer(), cart.facts().orderId(), "pay-cart-paid").attempt().id())
                .isEqualTo(cart.attempt().id());
        var success = cartSuccess(cart);
        assertThat(results.apply(success)).isEqualTo(VerifiedPaymentResultService.Result.APPLIED);
        assertThat(results.apply(success)).isEqualTo(VerifiedPaymentResultService.Result.ALREADY_PROCESSED);
        assertCartState(cart, "PAID", "COMMITTED");
        assertThat(cartBalances(cart)).isEqualTo(before);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_event WHERE action = 'PAYMENT_SUCCEEDED' AND resource_public_id = ?",
                Integer.class, cart.attempt().id())).isOne();
    }

    @Test
    void paidComponentsReadImmutableVoucherAndSeparateShippingSnapshots() {
        VoucherFlow voucher = voucherFlow("paid-snapshot", "CODE", "SNAPSHOT_" + shortId().toUpperCase(java.util.Locale.ROOT), null, 50_000);
        var itemId = voucher.flow().facts().items().getFirst().orderItemId();
        var original = paidComponents.read(voucher.flow().facts().orderId());
        assertThat(original).singleElement().satisfies(component -> {
            assertThat(component.key().type().name()).isEqualTo("ORDER_ITEM");
            assertThat(component.key().publicId()).isEqualTo(itemId);
            assertThat(component.amount()).isEqualByComparingTo("75000");
        });
        jdbc.update("UPDATE promotion SET name='Changed current promotion',fixed_amount=1000 WHERE public_id=?", voucher.revision());
        assertThat(paidComponents.read(voucher.flow().facts().orderId())).isEqualTo(original);

        CartFlow delivery = deliveryCartFlow("paid-shipping", 2);
        var components = paidComponents.read(delivery.facts().orderId());
        assertThat(components).hasSize(3);
        assertThat(components.stream().filter(c -> c.key().type().name().equals("SHIPPING")).toList())
                .singleElement().satisfies(c -> {
                    assertThat(c.key().publicId()).isEqualTo(delivery.facts().orderId());
                    assertThat(c.amount()).isEqualByComparingTo("80000");
                });
        assertThat(components.stream().filter(c -> c.key().type().name().equals("ORDER_ITEM"))
                .map(c -> c.amount().longValueExact()).toList()).containsExactlyInAnyOrder(1_490_000L, 1_800_000L);
        transactions.executeWithoutResult(status -> {
            jdbc.update("DELETE FROM commerce_order_item_adjustment WHERE order_item_public_id=?", itemId);
            assertThatThrownBy(() -> paidComponents.read(voucher.flow().facts().orderId()))
                    .isInstanceOfSatisfying(BusinessConflictException.class,
                            failure -> assertThat(failure.code()).isEqualTo("PAID_COMPONENT_SNAPSHOT_INVALID"));
            status.setRollbackOnly();
        });
    }

    @Test
    void paidComponentSnapshotIntegrityFixturesCoverItemDiscountFreeShippingFreeLineAndRounding() {
        CartFlow cart = deliveryCartFlow("component-matrix", 3);
        var ids = cart.facts().items().stream().map(CustomerOrder.ItemFacts::orderItemId).toList();
        record Example(long[] gross, long[] itemDiscount, long[] orderAllocation, long shipping,
                long shippingDiscount, long total, List<Long> paid) { }
        var examples = List.of(
                new Example(new long[]{100_000,100_000,1},new long[]{50_000,0,0},new long[]{0,0,0},0,0,150_001,List.of(50_000L,100_000L,1L)),
                new Example(new long[]{100_000,1,1},new long[]{0,0,0},new long[]{0,0,0},30_000,30_000,100_002,List.of(100_000L,1L,1L)),
                new Example(new long[]{100_000,100_000,1},new long[]{100_000,0,0},new long[]{0,0,0},0,0,100_001,List.of(100_000L,1L)),
                new Example(new long[]{1,1,1},new long[]{0,0,0},new long[]{1,1,0},0,0,1,List.of(1L)));
        for (var example : examples) transactions.executeWithoutResult(status -> {
            UUID orderId = cart.facts().orderId(), family=UUID.randomUUID(), revision=UUID.randomUUID();
            long gross=java.util.Arrays.stream(example.gross()).sum();
            long orderDiscount=java.util.Arrays.stream(example.orderAllocation()).sum();
            long discount=java.util.Arrays.stream(example.itemDiscount()).sum()+orderDiscount;
            jdbc.update("UPDATE commerce_order SET merchandise_amount=?,merchandise_discount_amount=?,shipping_fee_amount=?,shipping_discount_amount=?,total_amount=? WHERE public_id=?",
                    gross,discount,example.shipping(),example.shippingDiscount(),example.total(),orderId);
            UUID parent=UUID.randomUUID();
            if(orderDiscount>0) componentParent(orderId,parent,family,revision,"ORDER_AUTOMATIC",gross,orderDiscount);
            if(example.shippingDiscount()>0) componentParent(orderId,UUID.randomUUID(),family,revision,"SHIPPING",example.shipping(),example.shippingDiscount());
            for(int i=0;i<ids.size();i++) {
                jdbc.update("UPDATE commerce_order_item SET quantity=1,unit_price_amount=? WHERE public_id=?",example.gross()[i],ids.get(i));
                if(example.itemDiscount()[i]>0) componentChild(ids.get(i),null,family,revision,"ITEM",example.gross()[i],example.itemDiscount()[i]);
                if(orderDiscount>0) componentChild(ids.get(i),parent,family,revision,"ORDER_ALLOCATION",example.gross()[i],example.orderAllocation()[i]);
            }
            assertThat(paidComponents.read(orderId).stream().map(c -> c.amount().longValueExact()).toList())
                    .containsExactlyInAnyOrderElementsOf(example.paid());
            if(orderDiscount>0) {
                jdbc.update("UPDATE commerce_order_adjustment SET applied_amount=1 WHERE public_id=?",parent);
                assertThatThrownBy(()->paidComponents.read(orderId)).isInstanceOf(BusinessConflictException.class);
            }
            status.setRollbackOnly();
        });
    }

    private void componentParent(UUID order,UUID id,UUID family,UUID revision,String layer,long base,long amount) {
        jdbc.update("INSERT INTO commerce_order_adjustment(public_id,order_public_id,promotion_family_public_id,promotion_revision_public_id,revision_number,name_snapshot,effect_type,layer,qualifying_base_amount,applied_amount,priority,applied_at) VALUES(?,?,?,?,1,'Integrity fixture',?,?,?, ?,1,?)",
                id,order,family,revision,"SHIPPING".equals(layer)?"FREE_SHIPPING":"ORDER_FIXED",layer,base,amount,Timestamp.from(clock.instant()));
    }

    private void componentChild(UUID item,UUID parent,UUID family,UUID revision,String layer,long base,long amount) {
        jdbc.update("INSERT INTO commerce_order_item_adjustment(public_id,order_item_public_id,parent_order_adjustment_public_id,promotion_family_public_id,promotion_revision_public_id,revision_number,name_snapshot,effect_type,layer,qualifying_base_amount,applied_amount,priority,applied_at) VALUES(?,?,?,?,?,1,'Integrity fixture',?,?,?, ?,1,?)",
                UUID.randomUUID(),item,parent,family,revision,"ITEM".equals(layer)?"ITEM_FIXED":"ORDER_FIXED",layer,base,amount,Timestamp.from(clock.instant()));
    }

    @Test
    void deliveryVoidStoresShippingSeparatelyFromMerchandise() {
        CartFlow cart=deliveryCartFlow("separate-void",2);
        results.apply(cartSuccess(cart));
        voidProvider.next(VoidProvider.Outcome.SUCCEEDED);
        assertThat(cancellations.cancel(cart.customer(),cart.facts().orderId(),"separate-void").financialVoid().status())
                .isEqualTo("SUCCEEDED");
        var amounts=jdbc.query("""
                SELECT a.component_type,a.amount FROM payment_void_allocation a
                JOIN payment_void_operation o ON o.id=a.void_operation_id WHERE o.order_public_id=?
                """,(rs,n)->rs.getString(1)+":"+rs.getLong(2),cart.facts().orderId());
        assertThat(amounts).containsExactlyInAnyOrder("ORDER_ITEM:1490000","ORDER_ITEM:1800000","SHIPPING:80000");
    }

    @Test
    void discountedAndFreeItemsVoidTheirPaidAmountsAndRestoreEveryReservation() {
        for(long discount:List.of(50_000L,1_490_000L)) {
            CartFlow cart=cartFlow("item-paid-"+discount,2,null,discount);
            results.apply(cartSuccess(cart));
            voidProvider.next(VoidProvider.Outcome.DEFINITIVE_FAILED);
            assertThat(cancellations.cancel(cart.customer(),cart.facts().orderId(),"discount-cancel").financialVoid().status()).isEqualTo("FAILED_RETRYABLE");
            assertThat(cancellations.retry(cart.customer(),cart.facts().orderId(),"discount-retry").status()).isEqualTo("SUCCEEDED");
            var amounts=jdbc.queryForList("""
                    SELECT a.amount FROM payment_void_allocation a JOIN payment_void_operation o ON o.id=a.void_operation_id
                    WHERE o.order_public_id=? AND a.status='SUCCEEDED'
                    """,Long.class,cart.facts().orderId());
            assertThat(amounts).containsExactlyInAnyOrderElementsOf(discount==50_000?List.of(1_440_000L,1_800_000L):List.of(1_800_000L));
            assertCartMovements(cart,"CANCELLATION_RESTORE",2);
            assertCartState(cart,"CANCELLED","CANCELLED_RESTORED");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM payment_void_attempt a JOIN payment_void_operation o ON o.id=a.void_operation_id WHERE o.order_public_id=? AND calculation_version='SNAPSHOT_V2'",Integer.class,cart.facts().orderId())).isEqualTo(2);
        }
    }

    @Test
    void legacyCreatedAttemptAppliesAndRetriesWithItsStoredCalculationVersion() {
        CartFlow cart=deliveryCartFlow("legacy-retry",2);
        results.apply(cartSuccess(cart));
        var local=cancellationTransactions.cancel(cart.customer(),cart.facts().orderId(),"legacy-cancel");
        // Compatibility fixture represents a pre-upgrade attempt; no production history is rewritten.
        transactions.executeWithoutResult(status -> {
            jdbc.update("UPDATE payment_void_attempt SET calculation_version='LEGACY_V1' WHERE public_id=?",local.financial().attemptId());
            jdbc.update("DELETE FROM payment_void_allocation WHERE void_attempt_id=(SELECT id FROM payment_void_attempt WHERE public_id=?) AND component_type='SHIPPING'",local.financial().attemptId());
            var first=cart.facts().items().stream().map(CustomerOrder.ItemFacts::orderItemId).sorted(java.util.Comparator.comparing(UUID::toString)).findFirst().orElseThrow();
            jdbc.update("UPDATE payment_void_allocation SET amount=amount+80000 WHERE component_public_id=? AND void_attempt_id=(SELECT id FROM payment_void_attempt WHERE public_id=?)",first,local.financial().attemptId());
        });
        voidProvider.next(VoidProvider.Outcome.DEFINITIVE_FAILED);
        assertThat(voids.execute(local.financial()).status()).isEqualTo("FAILED_RETRYABLE");
        var original=jdbc.queryForList("SELECT amount FROM payment_void_allocation WHERE void_attempt_id=(SELECT id FROM payment_void_attempt WHERE public_id=?) ORDER BY component_public_id",Long.class,local.financial().attemptId());
        var retry=cancellations.retry(cart.customer(),cart.facts().orderId(),"legacy-retry");
        assertThat(retry.status()).isEqualTo("SUCCEEDED");
        assertThat(jdbc.queryForObject("SELECT calculation_version FROM payment_void_attempt WHERE public_id=?",String.class,retry.attemptId())).isEqualTo("LEGACY_V1");
        assertThat(jdbc.queryForList("SELECT amount FROM payment_void_allocation WHERE void_attempt_id=(SELECT id FROM payment_void_attempt WHERE public_id=?) ORDER BY component_public_id",Long.class,retry.attemptId())).isEqualTo(original);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM payment_void_allocation WHERE void_attempt_id=(SELECT id FROM payment_void_attempt WHERE public_id=?) AND status='RELEASED'",Integer.class,local.financial().attemptId())).isEqualTo(2);
        var from=clock.instant().atZone(ZoneId.of("Asia/Ho_Chi_Minh")).toLocalDate();
        var net=reports.netSales(cart.operations(),from,from.plusDays(1),cart.facts().locationId());
        var products=reports.productSales(cart.operations(),from,from.plusDays(1),cart.facts().locationId());
        assertThat(net.netSales()).isEqualTo("0");
        assertThat(net.unallocatedLegacyVoids()).isEqualTo("3370000");
        assertThat(net.merchandiseVoids()).isEqualTo("0");
        assertThat(net.shippingVoids()).isEqualTo("0");
        assertThat(products.netSales()).isEqualTo("3290000");
        assertThat(products.unallocatedLegacyVoids()).isEqualTo("3370000");
        assertThat(reports.reconciliation(cart.operations(),from,from.plusDays(1),cart.facts().locationId()).entries())
                .filteredOn(entry->entry.category().equals("VOID_LEGACY")).hasSize(2);
    }

    @Test
    void stackedItemOrderAndClaimDiscountsReconcileWithPaidAndFreeShippingAfterVoid() {
        for (boolean freeShipping : List.of(false, true)) {
            var delivery = new CustomerOrderService.FulfillmentRequest(PickupFulfillment.Type.DELIVERY, null,
                    new CustomerOrderService.DeliveryRequest("Test receiver", "0900000000", "79", "760", "DEMO-760-01", "Test address", null));
            CartFlow setup = cartFlow("stacked-" + freeShipping, 2, delivery, 50_000);
            orders.cancelOwn(setup.customer(), setup.facts().orderId());
            Timestamp now = Timestamp.from(clock.instant());
            UUID automaticFamily = UUID.randomUUID(), claimFamily = UUID.randomUUID(), claim = UUID.randomUUID();
            jdbc.update("INSERT INTO promotion_family(public_id,acquisition_mode,is_publicly_discoverable,created_at) VALUES(?,'AUTOMATIC',0,?)", automaticFamily, now);
            voucherRevision(setup.customer(), automaticFamily, 1, 20_000, null, null);
            jdbc.update("INSERT INTO promotion_family(public_id,acquisition_mode,is_publicly_discoverable,created_at) VALUES(?,'CLAIMABLE',1,?)", claimFamily, now);
            UUID revision = voucherRevision(setup.customer(), claimFamily, 1, 10_000, null, 1L);
            jdbc.update("INSERT INTO voucher_claim(public_id,promotion_family_public_id,claimed_revision_public_id,customer_account_public_id,status,claimed_at) VALUES(?,?,?,?,'CLAIMED',?)", claim, claimFamily, revision, setup.customer().publicId(), now);
            if (freeShipping) {
                UUID shippingFamily = UUID.randomUUID();
                jdbc.update("INSERT INTO promotion_family(public_id,acquisition_mode,is_publicly_discoverable,created_at) VALUES(?,'AUTOMATIC',0,?)", shippingFamily, now);
                jdbc.update("INSERT INTO promotion(family_public_id,public_id,revision_number,name,status,layer,effect_type,priority,valid_from,created_by_account_public_id,created_at,published_at) VALUES(?,?,1,'Stacked free shipping','PUBLISHED','SHIPPING','FREE_SHIPPING',100,?,?,?,?)",
                        shippingFamily, UUID.randomUUID(), Timestamp.from(clock.instant().minusSeconds(1)), setup.customer().publicId(), now, now);
            }
            var lines = setup.facts().items().stream().map(i -> new CartQuoteService.LineRequest(i.variantId(), i.quantity())).toList();
            var quote = cartPricing.quote(setup.customer(), lines, new CartQuoteService.FulfillmentQuote("DELIVERY", "79", "760", "DEMO-760-01"), PromotionService.VoucherSelection.claim(claim));
            var order = orders.checkoutCart(setup.customer(), quote.id(), lines, delivery, "stacked-checkout-" + freeShipping);
            var facts = transactions.execute(status -> orderRepository.findLockedByPublicId(order.id()).orElseThrow().paymentFacts());
            var attempt = payments.initiate(setup.customer(), order.id(), "stacked-pay-" + freeShipping).attempt();
            CartFlow cart = new CartFlow(setup.customer(), setup.operations(), facts, attempt);
            assertThat(facts.totalAmount()).isEqualTo(freeShipping ? 3_210_000 : 3_290_000);
            results.apply(cartSuccess(cart));
            voidProvider.next(VoidProvider.Outcome.SUCCEEDED);
            assertThat(cancellations.cancel(cart.customer(), order.id(), "stacked-cancel").financialVoid().status()).isEqualTo("SUCCEEDED");
            var allocated = jdbc.query("SELECT a.component_type,a.amount FROM payment_void_allocation a JOIN payment_void_operation o ON o.id=a.void_operation_id WHERE o.order_public_id=?",
                    (rs, row) -> rs.getString(1) + ":" + rs.getLong(2), order.id());
            assertThat(allocated).containsExactlyInAnyOrderElementsOf(freeShipping
                    ? List.of("ORDER_ITEM:1426667", "ORDER_ITEM:1783333")
                    : List.of("ORDER_ITEM:1426667", "ORDER_ITEM:1783333", "SHIPPING:80000"));
            assertThat(jdbc.queryForList("SELECT status FROM promotion_redemption WHERE order_public_id=?", String.class, order.id()))
                    .isNotEmpty().allMatch("REDEEMED"::equals);
            assertCartState(cart, "CANCELLED", "CANCELLED_RESTORED");
            assertCartMovements(cart, "CANCELLATION_RESTORE", 2);
            var from = clock.instant().atZone(ZoneId.of("Asia/Ho_Chi_Minh")).toLocalDate();
            var report = reports.netSales(cart.operations(), from, from.plusDays(1), facts.locationId());
            assertThat(report.itemDiscount()).isEqualTo("50000");
            assertThat(report.orderDiscount()).isEqualTo("20000");
            assertThat(report.voucherDiscount()).isEqualTo("10000");
            assertThat(report.shippingDiscount()).isEqualTo(freeShipping ? "80000" : "0");
            assertThat(report.shippingVoids()).isEqualTo(freeShipping ? "0" : "80000");
            assertThat(report.netSales()).isEqualTo("0");
            assertThat(reports.productSales(cart.operations(), from, from.plusDays(1), facts.locationId()).rows())
                    .hasSize(2).allSatisfy(row -> assertThat(row.netSales()).isEqualTo("0"));
        }
    }

    @Test
    void multiItemCancellationRestoresEveryLineAndVoidRetryPreservesComponentCapacity() {
        CartFlow cart = cartFlow("cart-void", 3);
        results.apply(cartSuccess(cart));
        var before = cartBalances(cart);
        voidProvider.next(VoidProvider.Outcome.DEFINITIVE_FAILED);
        var cancelled = cancellations.cancel(cart.customer(), cart.facts().orderId(), "cart-cancel");
        assertThat(cancelled.financialVoid().amount()).isEqualByComparingTo("3690000");
        assertThat(cancelled.financialVoid().status()).isEqualTo("FAILED_RETRYABLE");
        assertCartState(cart, "CANCELLED", "CANCELLED_RESTORED");
        assertCartAllocations(cart, 1, "RELEASED");
        var restored = cartBalances(cart);
        for (int index = 0; index < before.size(); index++) {
            assertThat(restored.get(index).onHand()).isEqualTo(before.get(index).onHand());
            assertThat(restored.get(index).reserved()).isZero();
        }
        int calls = voidProvider.calls();
        assertThat(cancellations.cancel(cart.customer(), cart.facts().orderId(), "cart-cancel").financialVoid().id())
                .isEqualTo(cancelled.financialVoid().id());
        assertThat(voidProvider.calls()).isEqualTo(calls);
        assertThat(cancellations.retry(cart.customer(), cart.facts().orderId(), "cart-retry").status()).isEqualTo("SUCCEEDED");
        assertThat(cancellations.retry(cart.customer(), cart.facts().orderId(), "cart-retry").generation()).isEqualTo(2);
        assertCartAllocations(cart, 1, "RELEASED");
        assertCartAllocations(cart, 2, "SUCCEEDED");
        assertCartMovements(cart, "CANCELLATION_RESTORE", 3);
        assertThat(cartBalances(cart)).isEqualTo(restored);

        CartFlow unknown = cartFlow("cart-unknown", 2);
        results.apply(cartSuccess(unknown));
        voidProvider.next(VoidProvider.Outcome.UNKNOWN);
        cancellations.cancel(unknown.customer(), unknown.facts().orderId(), "unknown-cancel");
        assertCartAllocations(unknown, 1, "ACTIVE");
        assertThatThrownBy(() -> cancellations.retry(unknown.customer(), unknown.facts().orderId(), "unknown-retry"))
                .isInstanceOf(BusinessConflictException.class);
        assertCartMovements(unknown, "CANCELLATION_RESTORE", 2);
    }

    @Test
    void multiItemExpiryThroughOneVariantReleasesWholeOrderAndLatePaymentRequiresReview() {
        CartFlow cart = cartFlow("cart-expiry", 2);
        clock.set(cart.attempt().expiresAt());
        expiry.expireForVariant(cart.facts().items().getLast().variantId());
        assertCartState(cart, "CANCELLED", "EXPIRED");
        assertThat(results.apply(cartSuccess(cart))).isEqualTo(VerifiedPaymentResultService.Result.APPLIED);
        assertThat(payments.readOwn(cart.customer(), cart.attempt().id()).status()).isEqualTo("REVIEW_REQUIRED");
        assertCartState(cart, "CANCELLED", "EXPIRED");
        assertThat(cartBalances(cart)).allMatch(balance -> balance.onHand() == 8 && balance.reserved() == 0);
    }

    @Test
    void multiItemPaymentWinsExpiryRaceWithoutPartiallyExpiringTheOrder() throws Exception {
        CartFlow cart = cartFlow("cart-payment-race", 3);
        var success = cartSuccess(cart);
        var before = cartBalances(cart);
        CountDownLatch applied = new CountDownLatch(1);
        CountDownLatch commit = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var payment = executor.submit(() -> transactions.execute(status -> {
                var outcome = results.apply(success);
                applied.countDown(); await(commit); return outcome;
            }));
            assertThat(applied.await(10, TimeUnit.SECONDS)).isTrue();
            clock.set(cart.attempt().expiresAt());
            var expirer = executor.submit(() -> expiry.expireForVariant(cart.facts().items().getLast().variantId()));
            commit.countDown();
            assertThat(payment.get(15, TimeUnit.SECONDS)).isEqualTo(VerifiedPaymentResultService.Result.APPLIED);
            expirer.get(15, TimeUnit.SECONDS);
        } finally { commit.countDown(); }
        assertCartState(cart, "PAID", "COMMITTED");
        assertThat(cartBalances(cart)).isEqualTo(before);
    }

    @Test
    void multiItemPaymentAndCancellationAuditFailureRollBackAllLines() {
        CartFlow cart = cartFlow("cart-rollback", 2);
        var before = cartBalances(cart);
        MDC.put(CorrelationIdFilter.MDC_KEY, "x".repeat(65));
        try {
            assertThatThrownBy(() -> results.apply(cartSuccess(cart))).isInstanceOf(org.springframework.dao.DataAccessException.class);
        } finally { MDC.remove(CorrelationIdFilter.MDC_KEY); }
        assertCartState(cart, "PENDING_PAYMENT", "ADOPTED");
        assertThat(payments.readOwn(cart.customer(), cart.attempt().id()).status()).isEqualTo("PENDING");
        assertThat(cartBalances(cart)).isEqualTo(before);
        results.apply(cartSuccess(cart));
        int calls = voidProvider.calls();
        MDC.put(CorrelationIdFilter.MDC_KEY, "x".repeat(65));
        try {
            assertThatThrownBy(() -> cancellations.cancel(cart.customer(), cart.facts().orderId(), "rollback-cancel"))
                    .isInstanceOf(org.springframework.dao.DataAccessException.class);
        } finally { MDC.remove(CorrelationIdFilter.MDC_KEY); }
        assertCartState(cart, "PAID", "COMMITTED");
        assertThat(cartBalances(cart)).isEqualTo(before);
        assertThat(voidProvider.calls()).isEqualTo(calls);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM payment_void_operation WHERE order_public_id = ?",
                Integer.class, cart.facts().orderId())).isZero();
        assertCartMovements(cart, "CANCELLATION_RESTORE", 0);
        cancellations.cancel(cart.customer(), cart.facts().orderId(), "rollback-cancel");
        assertCartMovements(cart, "CANCELLATION_RESTORE", 2);
    }

    @Test
    void multiItemVoidResultAndCancellationReplayUseConsistentLockOrder() throws Exception {
        CartFlow cart = cartFlow("cart-replay", 2);
        results.apply(cartSuccess(cart));
        var local = cancellationTransactions.cancel(cart.customer(), cart.facts().orderId(), "replay-cancel");
        assertThat(local.financial().request().amountVnd()).isEqualTo(cart.facts().totalAmount());
        voidResults.record(local.financial().attemptId(),
                new VoidProvider.Result(VoidProvider.Outcome.SUCCEEDED, "test", "00", "00", null, "0".repeat(64)));
        CountDownLatch applied = new CountDownLatch(1);
        CountDownLatch commit = new CountDownLatch(1);
        CountDownLatch replayStarted = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var result = executor.submit(() -> transactions.execute(status -> {
                orderRepository.findLockedByPublicId(cart.facts().orderId()).orElseThrow();
                applied.countDown(); await(commit);
                return voidResults.apply(cart.facts().orderId(), local.financial().operationId(), local.financial().attemptId());
            }));
            assertThat(applied.await(10, TimeUnit.SECONDS)).isTrue();
            var replay = executor.submit(() -> {
                replayStarted.countDown();
                return cancellations.cancel(cart.customer(), cart.facts().orderId(), "replay-cancel");
            });
            assertThat(replayStarted.await(10, TimeUnit.SECONDS)).isTrue();
            commit.countDown();
            assertThat(result.get(15, TimeUnit.SECONDS).status()).isEqualTo("SUCCEEDED");
            assertThat(replay.get(15, TimeUnit.SECONDS).financialVoid().status()).isEqualTo("SUCCEEDED");
        } finally { commit.countDown(); }
        assertCartAllocations(cart, 1, "SUCCEEDED");
        assertCartMovements(cart, "CANCELLATION_RESTORE", 2);
    }

    @Test
    void multiItemHandoverAndCancellationHaveOneWholeOrderWinner() throws Exception {
        for (boolean handoverWins : new boolean[] {true, false}) {
            CartFlow cart = cartFlow("cart-terminal-" + handoverWins, 2);
            results.apply(cartSuccess(cart));
            var pickup = fulfillments.create(cart.operations(), cart.facts().orderId());
            fulfillments.startPicking(cart.operations(), pickup.id());
            fulfillments.prepare(cart.operations(), pickup.id());
            CountDownLatch changed = new CountDownLatch(1);
            CountDownLatch commit = new CountDownLatch(1);
            try (var executor = Executors.newFixedThreadPool(2)) {
                var winner = executor.submit(() -> {
                    if (handoverWins) {
                        clock.pauseNextRead(changed, commit);
                        fulfillments.handover(cart.operations(), pickup.id(), "cart-handover");
                        return true;
                    }
                    return transactions.execute(status -> {
                        cancellationTransactions.cancel(cart.customer(), cart.facts().orderId(), "cart-cancel");
                        changed.countDown(); await(commit); return true;
                    });
                });
                assertThat(changed.await(10, TimeUnit.SECONDS)).isTrue();
                var loser = executor.submit(() -> {
                    if (handoverWins) cancellations.cancel(cart.customer(), cart.facts().orderId(), "cart-cancel");
                    else fulfillments.handover(cart.operations(), pickup.id(), "cart-handover");
                });
                commit.countDown();
                assertThat(winner.get(15, TimeUnit.SECONDS)).isTrue();
                assertThatThrownBy(() -> loser.get(15, TimeUnit.SECONDS)).hasCauseInstanceOf(BusinessConflictException.class);
            } finally { commit.countDown(); }
            assertCartState(cart, handoverWins ? "PAID" : "CANCELLED", handoverWins ? "CONSUMED" : "CANCELLED_RESTORED");
            assertCartMovements(cart, "PICKUP_HANDOVER", handoverWins ? 2 : 0);
            assertCartMovements(cart, "CANCELLATION_RESTORE", handoverWins ? 0 : 2);
            assertThat(cartBalances(cart)).allMatch(balance -> balance.reserved() == 0);
        }
    }

    @Test
    void multiItemDeliveryDispatchesAndDeliversExactlyOnce() {
        CartFlow cart = deliveryCartFlow("cart-delivery", 3);
        assertThat(results.apply(cartSuccess(cart))).isEqualTo(VerifiedPaymentResultService.Result.APPLIED);
        var delivery = fulfillments.create(cart.operations(), cart.facts().orderId());
        assertThat(delivery.type()).isEqualTo("DELIVERY");
        assertThat(delivery.receiverName()).isEqualTo("Nguyen Van A");
        assertThat(fulfillments.startPicking(cart.operations(), delivery.id()).status()).isEqualTo("PICKING");
        assertThat(fulfillments.prepare(cart.operations(), delivery.id()).status()).isEqualTo("PREPARED");

        var dispatched = fulfillments.dispatch(cart.operations(), delivery.id(), "delivery-dispatch");
        var dispatchReplay = fulfillments.dispatch(cart.operations(), delivery.id(), "delivery-dispatch");
        assertThat(dispatched.status()).isEqualTo("OUT_FOR_DELIVERY");
        assertThat(dispatchReplay.dispatchedAt()).isEqualTo(dispatched.dispatchedAt());
        assertCartState(cart, "PAID", "CONSUMED");
        assertCartMovements(cart, "DELIVERY_DISPATCH", 3);
        for (int index = 0; index < cart.facts().items().size(); index++) {
            assertThat(cartBalances(cart).get(index).reserved()).isZero();
            assertThat(cartBalances(cart).get(index).onHand())
                    .isEqualTo(8 - cart.facts().items().get(index).quantity());
        }

        var delivered = fulfillments.deliver(cart.operations(), delivery.id(), "delivery-complete");
        assertThat(fulfillments.deliver(cart.operations(), delivery.id(), "delivery-complete").deliveredAt())
                .isEqualTo(delivered.deliveredAt());
        assertThat(delivered.status()).isEqualTo("DELIVERED");
        assertCartMovements(cart, "DELIVERY_DISPATCH", 3);
        assertThatThrownBy(() -> cancellations.cancel(cart.customer(), cart.facts().orderId(), "late-delivery-cancel"))
                .isInstanceOf(BusinessConflictException.class).hasMessageContaining("Return workflow");
    }

    @Test
    void deliveryCancellationBeforeDispatchRestoresEveryLine() {
        CartFlow cart = deliveryCartFlow("delivery-cancel", 2);
        results.apply(cartSuccess(cart));
        var delivery = fulfillments.create(cart.operations(), cart.facts().orderId());
        fulfillments.startPicking(cart.operations(), delivery.id());
        fulfillments.prepare(cart.operations(), delivery.id());

        cancellations.cancel(cart.customer(), cart.facts().orderId(), "delivery-cancel");

        assertCartState(cart, "CANCELLED", "CANCELLED_RESTORED");
        assertCartMovements(cart, "CANCELLATION_RESTORE", 2);
        assertCartMovements(cart, "DELIVERY_DISPATCH", 0);
        assertThat(cartBalances(cart)).allMatch(balance -> balance.reserved() == 0 && balance.onHand() == 8);
        assertThatThrownBy(() -> fulfillments.dispatch(cart.operations(), delivery.id(), "late-dispatch"))
                .isInstanceOf(BusinessConflictException.class);
    }

    @Test
    void multiItemPickupCorrelationReturnsWhileCancellationWriterHoldsOrderX() throws Exception {
        CartFlow cart = cartFlow("cart-lock", 2);
        assertThat(results.apply(cartSuccess(cart))).isEqualTo(VerifiedPaymentResultService.Result.APPLIED);
        var pickup = fulfillments.create(cart.operations(), cart.facts().orderId());
        fulfillments.startPicking(cart.operations(), pickup.id());
        fulfillments.prepare(cart.operations(), pickup.id());
        var before = cartBalances(cart);
        var reader = Executors.newSingleThreadExecutor();
        try {
            var local = transactions.execute(status -> {
                // Table X covers every parent index access path; the lookup must touch only Fulfillment.
                Long internalOrderId = jdbc.queryForObject(
                        "SELECT id FROM commerce_order WITH (XLOCK, TABLOCK) WHERE public_id = ?",
                        Long.class, cart.facts().orderId());
                assertThat(jdbc.queryForObject(
                        "SELECT id FROM pickup_fulfillment WITH (UPDLOCK, ROWLOCK) WHERE public_id = ?",
                        Long.class, pickup.id())).isNotNull();
                var lookup = reader.submit(() -> pickupRepository.findOrderId(pickup.id()).orElseThrow());
                assertThat(lookup).succeedsWithin(10, TimeUnit.SECONDS).isEqualTo(internalOrderId);
                var cancellation = cancellationTransactions.cancel(cart.customer(), cart.facts().orderId(), "correlation-cancel");
                orderRepository.flush();
                return cancellation;
            });
            voidProvider.next(VoidProvider.Outcome.SUCCEEDED);
            assertThat(voids.execute(local.financial()).status()).isEqualTo("SUCCEEDED");
            var handover = reader.submit(() -> fulfillments.handover(cart.operations(), pickup.id(), "correlation-handover"));
            assertThatThrownBy(() -> handover.get(10, TimeUnit.SECONDS)).cause()
                    .isInstanceOfSatisfying(BusinessConflictException.class,
                            conflict -> assertThat(conflict.code()).isEqualTo("CANCELLATION_WON"));
        } finally {
            // TransactionTemplate has committed or rolled back before waiting for the reader to exit.
            reader.shutdownNow();
            assertThat(reader.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        }
        assertCartState(cart, "CANCELLED", "CANCELLED_RESTORED");
        assertCartAllocations(cart, 1, "SUCCEEDED");
        assertCartMovements(cart, "CANCELLATION_RESTORE", 2);
        assertCartMovements(cart, "PICKUP_HANDOVER", 0);
        assertThat(cartBalances(cart)).isEqualTo(before.stream()
                .map(balance -> new Balance(balance.onHand(), 0, balance.onHand())).toList());
    }

    private CartFlow cartFlow(String suffix, int count) {
        return cartFlow(suffix, count, null);
    }

    private CartFlow deliveryCartFlow(String suffix, int count) {
        return cartFlow(suffix, count, new CustomerOrderService.FulfillmentRequest(PickupFulfillment.Type.DELIVERY, null,
                new CustomerOrderService.DeliveryRequest("Nguyen Van A", "+84 912 345 678", "79", "760", "DEMO-760-01", "12 Nguyen Hue", null)));
    }

    private CartFlow cartFlow(String suffix, int count, CustomerOrderService.FulfillmentRequest fulfillment) {
        return cartFlow(suffix,count,fulfillment,0);
    }

    private CartFlow cartFlow(String suffix, int count, CustomerOrderService.FulfillmentRequest fulfillment, long firstItemDiscount) {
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

    private VoucherFlow voucherFlow(String suffix,String mode,String code,Long global,long amount) {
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

    private VoucherFlow voucherOrder(VoucherFlow source,String suffix) {
        var selection=source.code()==null?PromotionService.VoucherSelection.claim(source.claim()):PromotionService.VoucherSelection.code(source.code());
        var quote=cartPricing.quote(source.flow().customer(),source.lines(),null,selection);var order=orders.checkoutCart(source.flow().customer(),quote.id(),source.lines(),"voucher-"+suffix);
        var facts=transactions.execute(status->orderRepository.findLockedByPublicId(order.id()).orElseThrow().paymentFacts());
        var attempt=payments.initiate(source.flow().customer(),order.id(),"voucher-pay-"+suffix).attempt();
        return new VoucherFlow(new CartFlow(source.flow().customer(),source.flow().operations(),facts,attempt),source.family(),source.revision(),source.claim(),source.code(),source.lines(),source.otherLogin());
    }

    private UUID voucherRevision(SessionPrincipal customer,UUID family,int number,long amount,Long global){return voucherRevision(customer,family,number,amount,global,1L);}
    private UUID voucherRevision(SessionPrincipal customer,UUID family,int number,long amount,Long global,Long customerLimit){UUID revision=UUID.randomUUID();Timestamp now=Timestamp.from(clock.instant());jdbc.update("INSERT INTO promotion(family_public_id,public_id,revision_number,name,status,layer,effect_type,fixed_amount,global_usage_limit,per_customer_usage_limit,priority,valid_from,created_by_account_public_id,created_at,published_at,customer_summary,customer_terms) VALUES(?,?,?,?,'PUBLISHED','ORDER_AUTOMATIC','ORDER_FIXED',?,?,?,100,?,?,?,?,?,?)",family,revision,number,"Voucher snapshot "+number,amount,global,customerLimit,Timestamp.from(clock.instant().minusSeconds(1)),customer.publicId(),now,now,"Historical summary","Historical terms");return revision;}

    private PaymentProvider.VerifiedResult cartSuccess(CartFlow cart) {
        return provider.verify(signedCallback(cart.attempt().merchantTransactionReference(),
                Long.toUnsignedString(UUID.randomUUID().getLeastSignificantBits()), cart.facts().totalAmount(), "00", "00"));
    }

    private List<Balance> cartBalances(CartFlow cart) {
        return cart.facts().items().stream().map(item -> jdbc.queryForObject(
                "SELECT on_hand, reserved, on_hand - reserved FROM inventory_balance WHERE variant_id = (SELECT id FROM catalog_product_variant WHERE public_id = ?) AND location_id = (SELECT id FROM org_location WHERE public_id = ?)",
                (rs, row) -> new Balance(rs.getLong(1), rs.getLong(2), rs.getLong(3)), item.variantId(), item.locationId())).toList();
    }

    private void assertCartState(CartFlow cart, String orderStatus, String reservationStatus) {
        assertThat(orders.readOwn(cart.customer(), cart.facts().orderId()).status()).isEqualTo(orderStatus);
        assertThat(cart.facts().reservationIds()).allSatisfy(id ->
                assertThat(reservations.readOwn(cart.customer(), id).status()).isEqualTo(reservationStatus));
    }

    private void assertCartAllocations(CartFlow cart, int generation, String status) {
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

    private void assertCartMovements(CartFlow cart, String type, int expected) {
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM inventory_stock_movement WHERE order_public_id = ? AND operation_type = ?",
                Integer.class, cart.facts().orderId(), type)).isEqualTo(expected);
        assertThat(jdbc.queryForObject("SELECT COUNT(DISTINCT reservation_public_id) FROM inventory_stock_movement WHERE order_public_id = ? AND operation_type = ?",
                Integer.class, cart.facts().orderId(), type)).isEqualTo(expected);
    }

    private record Component(UUID id, long amount, String status) { }
    private record CartFlow(SessionPrincipal customer, SessionPrincipal operations, CustomerOrder.PaymentFacts facts,
            PaymentAttemptService.PaymentAttemptView attempt) { }
    private record VoucherFlow(CartFlow flow,UUID family,UUID revision,UUID claim,String code,List<CartQuoteService.LineRequest> lines,String otherLogin){}

    private Flow flow(String suffix, long stock) {
        Pending pending = pending(suffix, stock,false);
        var attempt = payments.initiate(pending.customer(), pending.order().id(), "pay-" + suffix).attempt();
        return new Flow(pending.variantId(), pending.locationId(), pending.customer(), pending.operations(), pending.order().id(),
                pending.order().reservationId(), pending.order().reservationExpiresAt(), attempt);
    }
    private Flow promotedFlow(String suffix,long stock){
        Pending pending=pending(suffix,stock,true);var attempt=payments.initiate(pending.customer(),pending.order().id(),"pay-"+suffix).attempt();
        return new Flow(pending.variantId(),pending.locationId(),pending.customer(),pending.operations(),pending.order().id(),pending.order().reservationId(),pending.order().reservationExpiresAt(),attempt);
    }

    private Flow paidFlow(String suffix, long stock) {
        Flow flow = flow(suffix, stock);
        assertThat(results.apply(verified(flow, Long.toString(Math.abs(UUID.randomUUID().getLeastSignificantBits())),
                125_000, "00", "00"))).isEqualTo(VerifiedPaymentResultService.Result.APPLIED);
        return flow;
    }

    private Pending pending(String suffix, long stock) {
        return pending(suffix,stock,false);
    }
    private Pending pending(String suffix, long stock,boolean promoted) {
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
    private String redemption(Flow flow){return jdbc.queryForObject("SELECT status FROM promotion_redemption WHERE order_public_id=?",String.class,flow.orderId());}
    private String redemption(CartFlow flow){return jdbc.queryForObject("SELECT status FROM promotion_redemption WHERE order_public_id=?",String.class,flow.facts().orderId());}
    private Object race(CountDownLatch ready,CountDownLatch start,java.util.concurrent.Callable<?> action)throws Exception{ready.countDown();await(start);try{return action.call();}catch(BusinessConflictException conflict){return conflict;}}

    private PaymentProvider.VerifiedResult verified(Flow flow, String transactionNo, long amount,
            String response, String status) {
        return provider.verify(signedCallback(flow.attempt().merchantTransactionReference(),
                transactionNo, amount, response, status));
    }
    private Map<String, String> callback(Flow flow, String transactionNo, long amount,
            String response, String status) {
        return callback(flow.attempt().merchantTransactionReference(), transactionNo, amount, response, status);
    }
    private Map<String, String> signedCallback(String reference, String transactionNo, long amount,
            String response, String status) {
        Map<String, String> callback = callback(reference, transactionNo, amount, response, status);
        sign(callback);
        return callback;
    }
    private Map<String, String> callback(String reference, String transactionNo, long amount,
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
    private static void sign(Map<String, String> values) {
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

    private List<String> returnEvents(UUID orderId, UUID sourceId) {
        return jdbc.queryForList("""
                SELECT event_type FROM notification_delivery WHERE order_public_id = ? AND source_public_id = ?
                """, String.class, orderId, sourceId);
    }

    private void assertPending(Flow flow) {
        assertThat(payments.readOwn(flow.customer(), flow.attempt().id()).status()).isEqualTo("PENDING");
        assertPendingOrderAndReservation(flow);
    }
    private void assertPendingOrderAndReservation(Flow flow) {
        assertThat(orders.readOwn(flow.customer(), flow.orderId()).status()).isEqualTo("PENDING_PAYMENT");
        assertThat(reservations.readOwn(flow.customer(), flow.reservationId()).status()).isEqualTo("ADOPTED");
    }
    private void assertPaidCommitted(Flow flow) {
        assertThat(orders.readOwn(flow.customer(), flow.orderId()).status()).isEqualTo("PAID");
        assertThat(reservations.readOwn(flow.customer(), flow.reservationId()).status()).isEqualTo("COMMITTED");
        assertThat(payments.readOwn(flow.customer(), flow.attempt().id()).status()).isEqualTo("SUCCEEDED");
        assertThat(balance(flow)).isEqualTo(new Balance(1, 1, 0));
    }
    private Balance balance(Flow flow) {
        return jdbc.queryForObject("SELECT on_hand, reserved, on_hand - reserved FROM inventory_balance "
                        + "WHERE variant_id = (SELECT id FROM catalog_product_variant WHERE public_id = ?) "
                        + "AND location_id = (SELECT id FROM org_location WHERE public_id = ?)",
                (rs, row) -> new Balance(rs.getLong(1), rs.getLong(2), rs.getLong(3)),
                flow.variantId(), flow.locationId());
    }
    private int movementCount(Flow flow, String type) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM inventory_stock_movement WHERE order_public_id = ? AND operation_type = ?",
                Integer.class, flow.orderId(), type);
    }
    private int movementTotal(Flow flow) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM inventory_stock_movement WHERE order_public_id = ?",
                Integer.class, flow.orderId());
    }
    private int voidCount(Flow flow) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM payment_void_operation WHERE order_public_id = ?",
                Integer.class, flow.orderId());
    }
    private int voidAttemptCount(Flow flow) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM payment_void_attempt attempts JOIN payment_void_operation operations ON operations.id = attempts.void_operation_id WHERE operations.order_public_id = ?",
                Integer.class, flow.orderId());
    }
    private String fulfillmentStatus(Flow flow) {
        return jdbc.queryForObject("SELECT status FROM pickup_fulfillment WHERE order_id = (SELECT id FROM commerce_order WHERE public_id = ?)",
                String.class, flow.orderId());
    }
    private String allocationStatus(Flow flow, int generation) {
        return jdbc.queryForObject("SELECT allocations.status FROM payment_void_allocation allocations JOIN payment_void_attempt attempts ON attempts.id = allocations.void_attempt_id JOIN payment_void_operation operations ON operations.id = attempts.void_operation_id WHERE operations.order_public_id = ? AND attempts.generation = ?",
                String.class, flow.orderId(), generation);
    }

    private SessionPrincipal bootstrapAdmin() {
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
    private SessionPrincipal principal(String login) {
        SessionPrincipal principal = (SessionPrincipal) users.loadUserByUsername(login);
        principal.eraseCredentials();
        return principal;
    }

    private HttpResponse<String> initiate(Browser browser, UUID orderId, String key) throws Exception {
        Csrf csrf = csrf(browser);
        return browser.client.send(HttpRequest.newBuilder(uri("/api/v1/orders/" + orderId + "/payments"))
                .header("Idempotency-Key", key).header(csrf.header(), csrf.token())
                .POST(HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.ofString());
    }
    private HttpResponse<String> reconcile(Browser browser, UUID attemptId, String key) throws Exception {
        Csrf csrf = csrf(browser);
        return browser.client.send(HttpRequest.newBuilder(
                uri("/api/v1/operations/payment-attempts/" + attemptId + "/reconcile"))
                .header("Idempotency-Key", key).header(csrf.header(), csrf.token())
                .POST(HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.ofString());
    }
    private void login(Browser browser, String username) throws Exception {
        Csrf csrf = csrf(browser);
        String body = "username=" + URLEncoder.encode(username, StandardCharsets.UTF_8) + "&password=" + PASSWORD;
        HttpResponse<String> response = browser.client.send(HttpRequest.newBuilder(uri("/api/v1/auth/login"))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .header(csrf.header(), csrf.token())
                .POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(200);
    }
    private Csrf csrf(Browser browser) throws Exception {
        JsonNode node = json.readTree(browser.client.send(HttpRequest.newBuilder(uri("/api/v1/auth/csrf")).GET().build(),
                HttpResponse.BodyHandlers.ofString()).body());
        return new Csrf(node.get("headerName").asString(), node.get("token").asString());
    }
    private HttpResponse<String> getPublic(String path) throws Exception {
        return HttpClient.newHttpClient().send(HttpRequest.newBuilder(uri(path)).GET().build(),
                HttpResponse.BodyHandlers.ofString());
    }
    private static String query(Map<String, String> values) {
        return values.entrySet().stream()
                .map(entry -> URLEncoder.encode(entry.getKey(), StandardCharsets.UTF_8) + "="
                        + URLEncoder.encode(entry.getValue(), StandardCharsets.UTF_8))
                .reduce((left, right) -> left + "&" + right).orElse("");
    }
    private URI uri(String path) { return URI.create("http://localhost:" + port + path); }
    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("Timed out waiting for test coordination");
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(exception);
        }
    }
    private static String shortId() { return UUID.randomUUID().toString().substring(0, 8); }

    private static final class Browser {
        private final HttpClient client = HttpClient.newBuilder()
                .cookieHandler(new CookieManager(null, CookiePolicy.ACCEPT_ALL))
                .followRedirects(HttpClient.Redirect.NEVER).build();
    }
    private record Csrf(String header, String token) { }
    private record Balance(long onHand, long reserved, long available) { }
    private record Pending(UUID variantId, UUID locationId, SessionPrincipal customer, SessionPrincipal operations,
            String customerLogin, String otherLogin, CustomerOrderService.OrderView order) { }
    private record Flow(UUID variantId, UUID locationId, SessionPrincipal customer, SessionPrincipal operations, UUID orderId,
            UUID reservationId, Instant expiresAt, PaymentAttemptService.PaymentAttemptView attempt) { }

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
