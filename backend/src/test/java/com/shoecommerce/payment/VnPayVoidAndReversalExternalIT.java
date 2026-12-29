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


class VnPayVoidAndReversalExternalIT extends VnPayExternalITSupport {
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

}
