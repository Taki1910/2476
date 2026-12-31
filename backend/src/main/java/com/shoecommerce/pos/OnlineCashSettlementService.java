package com.shoecommerce.pos;

import java.time.Clock;
import java.util.Map;
import java.util.UUID;

import com.shoecommerce.audit.AuditWriter;
import com.shoecommerce.identity.AuthorizationPolicy;
import com.shoecommerce.identity.PermissionCode;
import com.shoecommerce.identity.SessionPrincipal;
import com.shoecommerce.inventory.InventoryReservationService;
import com.shoecommerce.notification.NotificationIntents;
import com.shoecommerce.order.CustomerOrder;
import com.shoecommerce.order.OnlinePaymentMethod;
import com.shoecommerce.platform.api.BusinessConflictException;
import com.shoecommerce.platform.api.ResourceNotFoundException;
import com.shoecommerce.promotion.PromotionService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Participates in the locked fulfillment transition, including its final stock issue. */
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class OnlineCashSettlementService {
    private final CashierShiftRepository shifts;
    private final CashTenderRepository tenders;
    private final AuthorizationPolicy authorization;
    private final InventoryReservationService reservations;
    private final PromotionService promotions;
    private final AuditWriter audit;
    private final NotificationIntents intents;
    private final Clock clock;

    public OnlineCashSettlementService(CashierShiftRepository shifts, CashTenderRepository tenders,
            AuthorizationPolicy authorization, InventoryReservationService reservations,
            PromotionService promotions, AuditWriter audit, NotificationIntents intents, Clock clock) {
        this.shifts = shifts;
        this.tenders = tenders;
        this.authorization = authorization;
        this.reservations = reservations;
        this.promotions = promotions;
        this.audit = audit;
        this.intents = intents;
        this.clock = clock;
    }

    private CashierShift requireShift(SessionPrincipal actor, CustomerOrder order, UUID shiftId) {
        authorization.requirePermission(actor, PermissionCode.POS_SELL);
        var facts = order.paymentFacts();
        authorization.requireLocationAccess(actor, facts.locationId());
        return shifts.findLockedByPublicId(shiftId)
                .filter(s -> s.ownedBy(actor.accountId()) && s.register().location().publicId().equals(facts.locationId())
                        && s.register().location().branchPublicId().equals(facts.responsibleBranchId()))
                .orElseThrow(() -> new ResourceNotFoundException("SHIFT_NOT_FOUND", "Shift not found."));
    }
    
    public void collect(SessionPrincipal actor, CustomerOrder order, UUID shiftId, long amount) {
        var shift = requireShift(actor, order, shiftId);
        var location = shift.register().location();
        if (!shift.open()) throw new BusinessConflictException("SHIFT_CLOSED", "The Shift is closed.");
        if (!shift.register().enabled() || !location.enabled()) {
            throw new BusinessConflictException("REGISTER_UNAVAILABLE", "The Register or Location is unavailable.");
        }
        var facts = order.paymentFacts();
        var method = order.onlinePaymentMethod();
        if (!facts.pendingPayment() || (method != OnlinePaymentMethod.COD && method != OnlinePaymentMethod.PAY_AT_PICKUP)) {
            throw new BusinessConflictException("ORDER_NOT_PAYABLE", "Order is not eligible for cash collection.");
        }
        if (amount <= 0 || amount != facts.totalAmount() || !"VND".equals(facts.currency())) {
            throw new BusinessConflictException("CASH_AMOUNT_MISMATCH", "Collect the exact order total.");
        }
        promotions.lockUsage(order.publicId());
        var now = clock.instant();
        if (reservations.commitForSuccessfulPayment(facts.reservationIds(), now)
                != InventoryReservationService.PaymentCommit.COMMITTED) {
            throw new BusinessConflictException("RESERVATION_EXPIRED", "The order hold is no longer available.");
        }
        promotions.redeem(order.publicId(), now);
        order.markPaid(now);
        var tender = tenders.save(CashTender.accept(order, shift, amount, now));
        audit.append(actor, "ONLINE_CASH_COLLECTED", "CASH_TENDER", tender.publicId(), location.branchId(), location.id(),
                Map.of("orderId", order.publicId(), "shiftId", shiftId, "registerId", shift.register().publicId(),
                        "method", method.name(), "amount", amount, "currency", facts.currency()));
        intents.record(order.publicId(), "PAYMENT_RECEIVED", tender.publicId());
    }

    public void requireReceipt(SessionPrincipal actor, CustomerOrder order, UUID shiftId, long amount) {
        requireShift(actor, order, shiftId);
        tenders.findByOrder(order).filter(t -> t.shiftId().equals(shiftId) && t.amount() == amount)
                .orElseThrow(() -> new BusinessConflictException("IDEMPOTENCY_KEY_CONFLICT", "Cash receipt differs."));
    }
}
