package com.shoecommerce.payment;

import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.shoecommerce.audit.AuditWriter;
import com.shoecommerce.branch.Location;
import com.shoecommerce.branch.LocationRepository;
import com.shoecommerce.inventory.InventoryReservationService;
import com.shoecommerce.notification.NotificationIntents;
import com.shoecommerce.order.CustomerOrder;
import com.shoecommerce.order.CustomerOrderRepository;
import com.shoecommerce.promotion.PromotionService;

@Service
public class VerifiedPaymentResultService {
    private final PaymentAttemptRepository attempts;
    private final PaymentRepository payments;
    private final CustomerOrderRepository orders;
    private final InventoryReservationService reservations;
    private final LocationRepository locations;
    private final AuditWriter audit;
    private final Clock clock;
    private final PromotionService promotions;
    private final NotificationIntents intents;
    private final TransactionTemplate transactions;

    VerifiedPaymentResultService(PaymentAttemptRepository attempts, PaymentRepository payments,
            CustomerOrderRepository orders, InventoryReservationService reservations,
            LocationRepository locations, AuditWriter audit, Clock clock, PromotionService promotions,
            NotificationIntents intents, PlatformTransactionManager transactionManager) {
        this.transactions = new TransactionTemplate(transactionManager);
        this.attempts = attempts; this.payments = payments; this.orders = orders;
        this.reservations = reservations; this.locations = locations; this.audit = audit; this.clock = clock;
        this.promotions=promotions;
        this.intents = intents;
    }

    public Result apply(PaymentProvider.VerifiedResult result) {
        UUID attemptId = attempts.findPublicIdByMerchantReference(result.merchantReference()).orElse(null);
        if (attemptId == null) return Result.NOT_FOUND;
        UUID orderId = attempts.findOrderPublicId(attemptId).orElse(null);
        if (orderId == null) return Result.NOT_FOUND;
        return transactions.execute(status -> apply(result, lockAttempt(orderId, attemptId)));
    }

    LockedAttempt lockAttempt(UUID orderId, UUID attemptId) {
        CustomerOrder order = orders.findLockedByPublicId(orderId).orElseThrow();
        payments.findLockedByOrderId(orderId).orElseThrow();
        return new LockedAttempt(order, attempts.findLockedByPublicId(attemptId).orElseThrow());
    }

    Result apply(PaymentProvider.VerifiedResult result, LockedAttempt locked) {
        CustomerOrder order = locked.order();
        CustomerOrder.PaymentFacts facts = order.paymentFacts();
        UUID orderId = facts.orderId();
        PaymentAttempt attempt = locked.attempt();

        if (!"VNPAY".equals(attempt.provider())
                || !attempt.merchantTransactionReference().equals(result.merchantReference())) {
            return Result.NOT_FOUND;
        }
        if (!"VND".equals(attempt.currency())
                || attempt.amount().longValueExact() != result.amountVnd()
                || facts.totalAmount() != result.amountVnd()) {
            return Result.AMOUNT_MISMATCH;
        }
        if (result.providerTransactionNo() != null
                && attempts.existsByProviderAndProviderTransactionNoAndPublicIdNot(
                        attempt.provider(), result.providerTransactionNo(), attempt.publicId())) {
            return Result.ALREADY_PROCESSED;
        }
        if (attempt.sameProviderResult(result)) return Result.ALREADY_PROCESSED;

        Instant now = clock.instant();
        Location location = locations.findByPublicId(facts.locationId()).orElseThrow();
        if (!result.successful()) {
            if (!attempt.pending() || !facts.pendingPayment()) return Result.ALREADY_PROCESSED;
            attempt.applyFailure(result, now);
            audit(location, attempt, orderId, "PAYMENT_FAILED", result);
            return Result.APPLIED;
        }

        if (attempt.succeeded()) return Result.ALREADY_PROCESSED;
        if (!attempt.pending() || !facts.pendingPayment()) {
            attempt.requireReview(result, now);
            audit(location, attempt, orderId, "PAYMENT_REVIEW_REQUIRED", result);
            return Result.APPLIED;
        }

        promotions.lockUsage(orderId);
        InventoryReservationService.PaymentCommit commitment =
                reservations.commitForSuccessfulPayment(facts.reservationIds(), now);
        if (commitment == InventoryReservationService.PaymentCommit.COMMITTED) {
            attempt.applySuccess(result, now);
            promotions.redeem(orderId,now);
            order.markPaid(now);
            audit(location, attempt, orderId, "PAYMENT_SUCCEEDED", result);
            intents.record(orderId, "PAYMENT_RECEIVED", attempt.publicId());
            return Result.APPLIED;
        }

        if (commitment == InventoryReservationService.PaymentCommit.EXPIRED_RELEASED) promotions.release(orderId, now);
        if (order.paymentFacts().pendingPayment()) {
            order.expire(now);
            intents.record(orderId, "ORDER_CANCELLED", orderId);
        }
        attempt.requireReview(result, now);
        audit(location, attempt, orderId, "PAYMENT_REVIEW_REQUIRED", result);
        return Result.APPLIED;
    }

    Result applyReview(PaymentProvider.VerifiedResult result, LockedAttempt locked) {
        CustomerOrder.PaymentFacts facts = locked.order().paymentFacts();
        UUID orderId = facts.orderId();
        PaymentAttempt attempt = locked.attempt();
        if (!"VNPAY".equals(attempt.provider())
                || !attempt.merchantTransactionReference().equals(result.merchantReference())) return Result.NOT_FOUND;
        if (!"VND".equals(attempt.currency()) || attempt.amount().longValueExact() != result.amountVnd()
                || facts.totalAmount() != result.amountVnd()) return Result.AMOUNT_MISMATCH;
        if (attempt.sameProviderResult(result) || attempt.succeeded() || attempt.failed()) return Result.ALREADY_PROCESSED;
        Instant now = clock.instant();
        Location location = locations.findByPublicId(facts.locationId()).orElseThrow();
        attempt.requireReview(result, now);
        audit(location, attempt, orderId, "PAYMENT_REVIEW_REQUIRED", result);
        return Result.APPLIED;
    }

    private void audit(Location location, PaymentAttempt attempt, UUID orderId, String action,
            PaymentProvider.VerifiedResult result) {
        audit.appendIntegration("VNPAY", action, "PAYMENT_ATTEMPT", attempt.publicId(),
                location.branchId(), location.id(), Map.of(
                        "orderId", orderId,
                        "merchantReference", attempt.merchantTransactionReference(),
                        "providerTransactionNo", result.providerTransactionNo() == null ? "" : result.providerTransactionNo(),
                        "responseCode", result.responseCode(),
                        "transactionStatus", result.transactionStatus(),
                        "amount", attempt.amount(), "currency", attempt.currency(),
                        "paymentAttemptStatus", attempt.status()));
    }

    record LockedAttempt(CustomerOrder order, PaymentAttempt attempt) { }

    public enum Result { APPLIED, ALREADY_PROCESSED, NOT_FOUND, AMOUNT_MISMATCH }
}
