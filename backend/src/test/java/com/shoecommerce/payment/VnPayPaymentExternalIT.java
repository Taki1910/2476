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


class VnPayPaymentExternalIT extends VnPayExternalITSupport {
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

}
