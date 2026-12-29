package com.shoecommerce.fulfillment;

import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.context.annotation.Lazy;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import com.shoecommerce.audit.AuditWriter;
import com.shoecommerce.branch.Branch;
import com.shoecommerce.branch.BranchRepository;
import com.shoecommerce.branch.Location;
import com.shoecommerce.branch.LocationRepository;
import com.shoecommerce.identity.AuthorizationPolicy;
import com.shoecommerce.identity.PermissionCode;
import com.shoecommerce.identity.SessionPrincipal;
import com.shoecommerce.inventory.InventoryReservationService;
import com.shoecommerce.inventory.StockMovement;
import com.shoecommerce.inventory.StockMovementRepository;
import com.shoecommerce.notification.NotificationIntents;
import com.shoecommerce.order.OnlinePaymentMethod;
import com.shoecommerce.pos.OnlineCashSettlementService;
import com.shoecommerce.promotion.PromotionService;
import com.shoecommerce.order.CustomerOrder;
import com.shoecommerce.order.CheckoutHoldExpiryService;
import com.shoecommerce.order.CustomerOrderRepository;
import com.shoecommerce.payment.PaymentAttemptService;
import com.shoecommerce.platform.api.BusinessConflictException;

@Service
public class PickupFulfillmentService {
    private final PickupFulfillmentRepository fulfillments;
    private final CustomerOrderRepository orders;
    private final BranchRepository branches;
    private final LocationRepository locations;
    private final PaymentAttemptService payments;
    private final InventoryReservationService reservations;
    private final AuthorizationPolicy authorization;
    private final AuditWriter audit;
    private final StockMovementRepository movements;
    private final OnlineCashSettlementService settlement;
    private final PromotionService promotions;
    private final Clock clock;
    private final com.shoecommerce.identity.UserAccountRepository accounts;
    private final TransactionTemplate transactions;
    private final CheckoutHoldExpiryService expiry;
    private final NotificationIntents intents;

    public PickupFulfillmentService(PickupFulfillmentRepository fulfillments, CustomerOrderRepository orders,
            BranchRepository branches, LocationRepository locations, PaymentAttemptService payments,
            InventoryReservationService reservations, AuthorizationPolicy authorization, AuditWriter audit,
            StockMovementRepository movements, Clock clock, com.shoecommerce.identity.UserAccountRepository accounts,
            PlatformTransactionManager transactionManager, OnlineCashSettlementService settlement,
            PromotionService promotions, @Lazy CheckoutHoldExpiryService expiry, NotificationIntents intents) {
        this.expiry = expiry;
        this.intents = intents;
        this.settlement = settlement;
        this.promotions = promotions;
        this.fulfillments = fulfillments; this.orders = orders; this.branches = branches; this.locations = locations;
        this.payments = payments; this.reservations = reservations; this.authorization = authorization;
        this.audit = audit; this.movements = movements; this.clock = clock;
        this.accounts = accounts;
        this.transactions = new TransactionTemplate(transactionManager);
    }

    @Transactional
    public PickupFulfillmentView create(SessionPrincipal actor, UUID orderId) {
        authorization.requirePermission(actor, PermissionCode.FULFILL_ORDER);
        CustomerOrder order = orders.findLockedByPublicId(orderId)
                .orElseThrow(() -> new IllegalArgumentException("Order not found"));
        CustomerOrder.PaymentFacts facts = order.paymentFacts();
        authorization.requireLocationAccess(actor, facts.locationId());
        if (!"PAID".equals(order.paymentStatus())) {
            throw new BusinessConflictException("Order is not eligible for pickup fulfillment");
        }
        PickupFulfillment existing = fulfillments.findLockedByOrder(order).orElse(null);
        if (existing != null && order.cartCheckout()) return view(existing);
        if (existing != null) {
            throw new BusinessConflictException("Order already has a pickup fulfillment");
        }

        Branch branch = branches.findByPublicId(facts.responsibleBranchId()).filter(Branch::enabled)
                .orElseThrow(() -> new BusinessConflictException("Order Branch is not eligible for fulfillment"));
        Location location = locations.findByPublicId(facts.locationId()).filter(Location::enabled)
                .orElseThrow(() -> new BusinessConflictException("Order Location is not eligible for fulfillment"));
        if (!location.branchPublicId().equals(branch.publicId())) {
            throw new BusinessConflictException("Order Branch and fulfillment Location are inconsistent");
        }
        payments.requireSucceededForFulfillment(orderId);
        reservations.requireConsumedForFulfillment(facts.reservationIds(), facts.locationId());

        PickupFulfillment fulfillment = fulfillments.save(PickupFulfillment.create(order, branch, location, clock.instant()));
        audit.append(actor, "PICKUP_FULFILLMENT_CREATED", "PICKUP_FULFILLMENT", fulfillment.publicId(),
                branch.id(), location.id(), Map.of("orderId", orderId));
        return view(fulfillment);
    }

    @Transactional
    public PickupFulfillmentView createIntent(SessionPrincipal actor, CustomerOrder order, Location location,
            PickupFulfillment.Type type, PickupFulfillment.DeliveryDetails delivery, Instant now) {
        authorization.requirePermission(actor, PermissionCode.ORDER_PLACE);
        if (fulfillments.existsByOrder(order)) throw new BusinessConflictException("Order already has a fulfillment intent");
        Branch branch = branches.findByPublicId(location.branchPublicId()).filter(Branch::enabled)
                .orElseThrow(() -> new BusinessConflictException("Fulfillment Branch is not enabled"));
        if (!location.enabled()) throw new BusinessConflictException("Fulfillment Location is not enabled");
        PickupFulfillment fulfillment = fulfillments.save(PickupFulfillment.create(order, branch, location, type, delivery, now));
        audit.append(actor, "FULFILLMENT_INTENT_CREATED", "FULFILLMENT", fulfillment.publicId(),
                branch.id(), location.id(), Map.of("orderId", order.publicId(), "type", type.name()));
        return view(fulfillment);
    }

    public PickupFulfillmentView startPicking(SessionPrincipal actor, UUID fulfillmentId) {
        authorization.requirePermission(actor, PermissionCode.FULFILL_ORDER);
        long orderId = requireOrderId(fulfillmentOrderId(fulfillmentId), "Pickup fulfillment not found");
        return withCurrentHold(actor, fulfillmentId, false, status -> startPicking(actor, fulfillmentId, orderId));
    }

    private PickupFulfillmentView startPicking(SessionPrincipal actor, UUID fulfillmentId, long orderId) {
        orders.findLockedById(orderId).orElseThrow();
        PickupFulfillment fulfillment = fulfillments.findLockedByPublicId(fulfillmentId)
                .orElseThrow(() -> new IllegalArgumentException("Pickup fulfillment not found"));
        Location location = fulfillment.location();
        authorization.requireLocationAccess(actor, location.publicId());
        if (!fulfillment.pending()) {
            throw new BusinessConflictException("Pickup fulfillment is not pending");
        }

        Branch branch = fulfillment.branch();
        CustomerOrder order = fulfillment.order();
        CustomerOrder.PaymentFacts facts = order.paymentFacts();
        if (!branch.enabled() || !location.enabled()
                || !location.branchPublicId().equals(branch.publicId())
                || !facts.responsibleBranchId().equals(branch.publicId())
                || !facts.locationId().equals(location.publicId())) {
            throw new BusinessConflictException("Pickup fulfillment Branch and Location are inconsistent");
        }
        requireStock(order);

        fulfillment.startPicking(clock.instant());
        audit.append(actor, "PICKUP_PICKING_STARTED", "PICKUP_FULFILLMENT", fulfillment.publicId(),
                branch.id(), location.id(), Map.of("orderId", facts.orderId()));
        return view(fulfillment);
    }

    public PickupFulfillmentView prepare(SessionPrincipal actor, UUID fulfillmentId) {
        authorization.requirePermission(actor, PermissionCode.FULFILL_ORDER);
        long orderId = requireOrderId(fulfillmentOrderId(fulfillmentId), "Pickup fulfillment not found");
        return withCurrentHold(actor, fulfillmentId, false, status -> prepare(actor, fulfillmentId, orderId));
    }

    private PickupFulfillmentView prepare(SessionPrincipal actor, UUID fulfillmentId, long internalOrderId) {
        CustomerOrder order = orders.findLockedById(internalOrderId).orElseThrow();
        UUID orderId = order.paymentFacts().orderId();
        PickupFulfillment fulfillment = fulfillments.findLockedByPublicId(fulfillmentId).orElseThrow();
        authorization.requireLocationAccess(actor, fulfillment.location().publicId());
        requireStock(order);
        try { fulfillment.prepare(actor.publicId(), clock.instant()); }
        catch (IllegalStateException exception) { throw new BusinessConflictException("PICKUP_NOT_PREPARABLE", exception.getMessage()); }
        audit.append(actor, "PICKUP_PREPARED", "PICKUP_FULFILLMENT", fulfillment.publicId(),
                fulfillment.branch().id(), fulfillment.location().id(), Map.of("orderId", orderId));
        if (fulfillment.fulfillmentType() == PickupFulfillment.Type.PICKUP) {
            intents.record(orderId, "READY_FOR_PICKUP", fulfillment.publicId());
        }
        return view(fulfillment);
    }

    public PickupFulfillmentView handover(SessionPrincipal actor, UUID fulfillmentId, String idempotencyKey) {
        authorization.requirePermission(actor, PermissionCode.FULFILL_ORDER);
        validateKey(idempotencyKey);
        Optional<Long> orderId = fulfillmentOrderId(fulfillmentId);
        return transactions.execute(status -> handover(actor, fulfillmentId, idempotencyKey, orderId));
    }

    private PickupFulfillmentView handover(SessionPrincipal actor, UUID fulfillmentId, String idempotencyKey,
            Optional<Long> fulfillmentOrderId) {
        // ponytail: serialize one employee's handover keys; use command claims if per-employee throughput requires it.
        accounts.findByPublicIdForUpdate(actor.publicId()).orElseThrow();
        UUID replayId = fulfillments.findHandoverReplayId(actor.publicId(), idempotencyKey).orElse(null);
        if (replayId != null && !replayId.equals(fulfillmentId)) {
            throw new BusinessConflictException("IDEMPOTENCY_KEY_CONFLICT", "This handover key belongs to another pickup.");
        }
        long internalOrderId = requireOrderId(fulfillmentOrderId, "Pickup fulfillment not found");
        CustomerOrder order = orders.findLockedById(internalOrderId).orElseThrow();
        UUID orderId = order.paymentFacts().orderId();
        PickupFulfillment fulfillment = fulfillments.findLockedByPublicId(fulfillmentId).orElseThrow();
        authorization.requireLocationAccess(actor, fulfillment.location().publicId());
        if (fulfillment.handedOver()) {
            if (replayId != null) return view(fulfillment);
            throw new BusinessConflictException("PICKUP_ALREADY_HANDED_OVER", "Pickup was already handed over.");
        }
        if (fulfillment.cancelled()) {
            throw new BusinessConflictException("CANCELLATION_WON", "Order cancellation already won the fulfillment fence.");
        }
        CustomerOrder.PaymentFacts facts = order.paymentFacts();
        if (!facts.paid()) throw new BusinessConflictException("ORDER_NOT_PAID", "Only a paid Order can be handed over.");
        var now = clock.instant();
        var stocks = reservations.handoverCommitted(facts.reservationIds(), now);
        try { fulfillment.handover(actor.publicId(), idempotencyKey, now); }
        catch (IllegalStateException exception) { throw new BusinessConflictException("PICKUP_NOT_READY", exception.getMessage()); }
        String movementKey = "H:" + UUID.nameUUIDFromBytes((actor.publicId() + ":" + idempotencyKey).getBytes());
        for (var stock : stocks) movements.save(StockMovement.create(StockMovement.Type.PICKUP_HANDOVER,
                movementKey + ":" + stock.reservationId(), orderId, actor.publicId(), stock, now));
        audit.append(actor, "PICKUP_HANDED_OVER", "PICKUP_FULFILLMENT", fulfillment.publicId(),
                fulfillment.branch().id(), fulfillment.location().id(), Map.of("orderId", orderId,
                        "items", stocks, "onHandDelta", -facts.quantity(), "reservedDelta", -facts.quantity()));
        intents.record(orderId, "PICKED_UP", fulfillment.publicId());
        return view(fulfillment);
    }

    public PickupFulfillmentView dispatch(SessionPrincipal actor, UUID fulfillmentId, String idempotencyKey) {
        authorization.requirePermission(actor, PermissionCode.FULFILL_ORDER);
        validateKey(idempotencyKey);
        Optional<Long> orderId = fulfillmentOrderId(fulfillmentId);
        return transactions.execute(status -> dispatch(actor, fulfillmentId, idempotencyKey, orderId));
    }

    private PickupFulfillmentView dispatch(SessionPrincipal actor, UUID fulfillmentId, String idempotencyKey,
            Optional<Long> fulfillmentOrderId) {
        accounts.findByPublicIdForUpdate(actor.publicId()).orElseThrow();
        UUID replayId = fulfillments.findDispatchReplayId(actor.publicId(), idempotencyKey).orElse(null);
        if (replayId != null && !replayId.equals(fulfillmentId)) {
            throw new BusinessConflictException("IDEMPOTENCY_KEY_CONFLICT", "This dispatch key belongs to another fulfillment.");
        }
        long internalOrderId = requireOrderId(fulfillmentOrderId, "Fulfillment not found");
        CustomerOrder order = orders.findLockedById(internalOrderId).orElseThrow();
        PickupFulfillment fulfillment = fulfillments.findLockedByPublicId(fulfillmentId).orElseThrow();
        authorization.requireLocationAccess(actor, fulfillment.location().publicId());
        if (fulfillment.dispatched()) {
            if (replayId != null) return view(fulfillment);
            throw new BusinessConflictException("DELIVERY_ALREADY_DISPATCHED", "Delivery was already dispatched.");
        }
        if (fulfillment.cancelled()) {
            throw new BusinessConflictException("CANCELLATION_WON", "Order cancellation already won the fulfillment fence.");
        }
        CustomerOrder.PaymentFacts facts = order.paymentFacts();
        if (order.onlinePaymentMethod() == OnlinePaymentMethod.COD) {
            requireStock(order);
            try { fulfillment.dispatch(actor.publicId(), idempotencyKey, clock.instant()); }
            catch (IllegalStateException exception) { throw new BusinessConflictException("DELIVERY_NOT_READY", exception.getMessage()); }
            audit.append(actor, "COD_DISPATCHED", "FULFILLMENT", fulfillmentId,
                    fulfillment.branch().id(), fulfillment.location().id(), Map.of("orderId", facts.orderId()));
            intents.record(facts.orderId(), "OUT_FOR_DELIVERY", fulfillment.publicId());
            return view(fulfillment);
        }
        if (!facts.paid()) throw new BusinessConflictException("ORDER_NOT_PAID", "Only a paid Order can be dispatched.");
        var now = clock.instant();
        var stocks = reservations.handoverCommitted(facts.reservationIds(), now);
        try { fulfillment.dispatch(actor.publicId(), idempotencyKey, now); }
        catch (IllegalStateException exception) { throw new BusinessConflictException("DELIVERY_NOT_READY", exception.getMessage()); }
        String movementKey = "D:" + UUID.nameUUIDFromBytes((actor.publicId() + ":" + idempotencyKey).getBytes());
        for (var stock : stocks) movements.save(StockMovement.create(StockMovement.Type.DELIVERY_DISPATCH,
                movementKey + ":" + stock.reservationId(), facts.orderId(), actor.publicId(), stock, now));
        audit.append(actor, "DELIVERY_DISPATCHED", "FULFILLMENT", fulfillment.publicId(),
                fulfillment.branch().id(), fulfillment.location().id(), Map.of("orderId", facts.orderId(),
                        "items", stocks, "onHandDelta", -facts.quantity(), "reservedDelta", -facts.quantity()));
        intents.record(facts.orderId(), "OUT_FOR_DELIVERY", fulfillment.publicId());
        return view(fulfillment);
    }

    public PickupFulfillmentView deliver(SessionPrincipal actor, UUID fulfillmentId, String idempotencyKey) {
        authorization.requirePermission(actor, PermissionCode.FULFILL_ORDER);
        validateKey(idempotencyKey);
        Optional<Long> orderId = fulfillmentOrderId(fulfillmentId);
        return transactions.execute(status -> deliver(actor, fulfillmentId, idempotencyKey, orderId));
    }

    private PickupFulfillmentView deliver(SessionPrincipal actor, UUID fulfillmentId, String idempotencyKey,
            Optional<Long> fulfillmentOrderId) {
        accounts.findByPublicIdForUpdate(actor.publicId()).orElseThrow();
        UUID replayId = fulfillments.findDeliveryReplayId(actor.publicId(), idempotencyKey).orElse(null);
        if (replayId != null && !replayId.equals(fulfillmentId)) {
            throw new BusinessConflictException("IDEMPOTENCY_KEY_CONFLICT", "This delivery key belongs to another fulfillment.");
        }
        long internalOrderId = requireOrderId(fulfillmentOrderId, "Fulfillment not found");
        CustomerOrder order = orders.findLockedById(internalOrderId).orElseThrow();
        PickupFulfillment fulfillment = fulfillments.findLockedByPublicId(fulfillmentId).orElseThrow();
        authorization.requireLocationAccess(actor, fulfillment.location().publicId());
        if (fulfillment.delivered()) {
            if (replayId != null) return view(fulfillment);
            throw new BusinessConflictException("DELIVERY_ALREADY_COMPLETED", "Delivery was already completed.");
        }
        if (!order.paymentFacts().paid()) throw new BusinessConflictException("ORDER_NOT_PAID", "Only a paid Order can be delivered.");
        try { fulfillment.deliver(actor.publicId(), idempotencyKey, clock.instant()); }
        catch (IllegalStateException exception) { throw new BusinessConflictException("DELIVERY_NOT_DISPATCHED", exception.getMessage()); }
        audit.append(actor, "DELIVERY_COMPLETED", "FULFILLMENT", fulfillment.publicId(),
                fulfillment.branch().id(), fulfillment.location().id(), Map.of("orderId", order.publicId()));
        intents.record(order.publicId(), "DELIVERED", fulfillment.publicId());
        return view(fulfillment);
    }

    private void requireStock(CustomerOrder order) {
        var facts = order.paymentFacts();
        if (facts.pendingPayment() && (order.onlinePaymentMethod() == OnlinePaymentMethod.COD
                || order.onlinePaymentMethod() == OnlinePaymentMethod.PAY_AT_PICKUP)) {
            reservations.requireAdoptedForFulfillment(facts.reservationIds(), facts.locationId(), clock.instant());
            return;
        }
        if (!facts.paid()) throw new BusinessConflictException("ORDER_NOT_PAID", "Order cannot be prepared.");
        payments.requireSucceededForFulfillment(facts.orderId());
        reservations.requireConsumedForFulfillment(facts.reservationIds(), facts.locationId());
    }

    public void cancelUnpaid(CustomerOrder order, Instant now) {
        cancelUnpaid(order, now, order.paymentFacts().ownerAccountId());
    }

    public void expireUnpaid(CustomerOrder order, Instant now) {
        cancelUnpaid(order, now, null);
    }

    private void cancelUnpaid(CustomerOrder order, Instant now, UUID actorId) {
        var fulfillment = fulfillments.findLockedByOrder(order).orElseThrow();
        if (fulfillment.dispatched() || fulfillment.handedOver()) {
            throw new BusinessConflictException("ORDER_NOT_CANCELLABLE", "Order has already left the location.");
        }
        fulfillment.cancel(actorId, now);
        if (actorId == null) {
            audit.appendSystem("UNPAID_PICKUP_EXPIRED", "FULFILLMENT", fulfillment.publicId(),
                    fulfillment.branch().id(), fulfillment.location().id(), Map.of("orderId", order.publicId()));
        }
    }

    private PickupFulfillmentView withCurrentHold(SessionPrincipal actor, UUID id, boolean preparedOnly,
            TransactionCallback<PickupFulfillmentView> action) {
        if (expiry.expireStaffPickups(actor.accountId(), null, id, preparedOnly)) {
            throw new BusinessConflictException("RESERVATION_EXPIRED", "Order reservation has expired.");
        }
        try {
            return transactions.execute(action);
        } catch (BusinessConflictException conflict) {
            // The deadline can pass while waiting for locks. Release only after rollback drops them.
            if ("RESERVATION_EXPIRED".equals(conflict.code())) {
                expiry.expireStaffPickups(actor.accountId(), null, id, preparedOnly);
            }
            throw conflict;
        }
    }

    public PickupFulfillmentView collectCash(SessionPrincipal actor, UUID id, String key, UUID shiftId, long amount) {
        authorization.requirePermission(actor, PermissionCode.POS_SELL);
        validateKey(key);
        long orderId = requireOrderId(fulfillmentOrderId(id), "Fulfillment not found");
        return withCurrentHold(actor, id, true, status -> {
            accounts.findByPublicIdForUpdate(actor.publicId()).orElseThrow();
            CustomerOrder order = orders.findLockedById(orderId).orElseThrow();
            var f = fulfillments.findLockedByPublicId(id).orElseThrow();
            authorization.requireLocationAccess(actor, f.location().publicId());
            boolean cod = order.onlinePaymentMethod() == OnlinePaymentMethod.COD;
            if (!(cod && f.fulfillmentType() == PickupFulfillment.Type.DELIVERY
                    || order.onlinePaymentMethod() == OnlinePaymentMethod.PAY_AT_PICKUP
                    && f.fulfillmentType() == PickupFulfillment.Type.PICKUP)) {
                throw new BusinessConflictException("CASH_NOT_ELIGIBLE", "This order does not accept cash.");
            }
            var delivery = fulfillments.findDeliveryReplayId(actor.publicId(), key);
            var pickup = fulfillments.findHandoverReplayId(actor.publicId(), key);
            if (delivery.isPresent() || pickup.isPresent()) {
                if ((cod ? delivery : pickup).filter(id::equals).isEmpty()) throw keyConflict();
                settlement.requireReceipt(actor, order, shiftId, amount);
                return view(f);
            }
            var facts = order.paymentFacts();
            if (!facts.pendingPayment() || !(cod ? f.dispatched() && !f.delivered() : f.prepared())
                    || !facts.locationId().equals(f.location().publicId())
                    || !facts.responsibleBranchId().equals(f.branch().publicId())) {
                throw new BusinessConflictException("CASH_NOT_READY", "Order is not ready for cash collection.");
            }
            settlement.collect(actor, order, shiftId, amount);
            var now = clock.instant();
            var stocks = reservations.handoverCommitted(facts.reservationIds(), now);
            if (cod) f.deliver(actor.publicId(), key, now);
            else f.handover(actor.publicId(), key, now);
            var type = cod ? StockMovement.Type.DELIVERY_DISPATCH : StockMovement.Type.PICKUP_HANDOVER;
            for (var stock : stocks) movements.save(StockMovement.create(type,
                    "C:" + id + ":" + stock.reservationId(), facts.orderId(), actor.publicId(), stock, now));
            audit.append(actor, cod ? "DELIVERY_COMPLETED" : "PICKUP_HANDED_OVER", "FULFILLMENT", id,
                    f.branch().id(), f.location().id(), Map.of("orderId", facts.orderId(), "items", stocks,
                            "onHandDelta", -facts.quantity(), "reservedDelta", -facts.quantity()));
            intents.record(facts.orderId(), cod ? "DELIVERED" : "PICKED_UP", id);
            return view(f);
        });
    }

    public PickupFulfillmentView refuseCod(SessionPrincipal actor, UUID id, String key) {
        authorization.requirePermission(actor, PermissionCode.FULFILL_ORDER);
        validateKey(key);
        long orderId = requireOrderId(fulfillmentOrderId(id), "Fulfillment not found");
        return transactions.execute(status -> {
            accounts.findByPublicIdForUpdate(actor.publicId()).orElseThrow();
            var order = orders.findLockedById(orderId).orElseThrow();
            var f = fulfillments.findLockedByPublicId(id).orElseThrow();
            authorization.requireLocationAccess(actor, f.location().publicId());
            var prior = fulfillments.findRefusalReplayId(actor.publicId(), key);
            if (prior.isPresent()) {
                if (!prior.get().equals(id)) throw keyConflict();
                return view(f);
            }
            var facts = order.paymentFacts();
            if (order.onlinePaymentMethod() != OnlinePaymentMethod.COD || !facts.pendingPayment()
                    || !f.dispatched() || f.delivered() || !facts.locationId().equals(f.location().publicId())) {
                throw new BusinessConflictException("COD_NOT_REFUSABLE", "Only an in-transit COD order may be refused.");
            }
            var now = clock.instant();
            promotions.lockUsage(order.publicId());
            promotions.release(order.publicId(), now);
            reservations.releaseRefusedCod(actor, facts.reservationIds(), facts.locationId(), now);
            order.refuseCod(now);
            f.refuse(actor.publicId(), key, now);
            audit.append(actor, "COD_REFUSED", "FULFILLMENT", id, f.branch().id(), f.location().id(),
                    Map.of("orderId", order.publicId(), "reservedDelta", -facts.quantity()));
            intents.record(order.publicId(), "ORDER_CANCELLED", id);
            return view(f);
        });
    }

    private static BusinessConflictException keyConflict() {
        return new BusinessConflictException("IDEMPOTENCY_KEY_CONFLICT", "Key belongs to another fulfillment.");
    }

    private Optional<Long> fulfillmentOrderId(UUID fulfillmentId) {
        // Bring only the immutable FK into the write transaction, which locks Order before Fulfillment.
        return fulfillments.findOrderId(fulfillmentId);
    }

    private static long requireOrderId(Optional<Long> orderId, String message) {
        return orderId.orElseThrow(() -> new IllegalArgumentException(message));
    }

    public record PickupFulfillmentView(UUID id, UUID orderId, UUID branchId, UUID locationId, String type,
            String status, Instant createdAt, Instant pickingStartedAt, Instant preparedAt, Instant handedOverAt,
            Instant dispatchedAt, Instant deliveredAt, Instant cancelledAt, String receiverName,
            String receiverPhone, String deliveryProvinceCode, String deliveryProvinceLabel,
            String deliveryDistrictCode, String deliveryDistrictLabel, String deliveryWardCode,
            String deliveryWardLabel, String deliveryAddressLine, String addressResolutionVersion,
            String deliveryAddress, String deliveryNote, long deliveryFeeAmount) { }

    private static PickupFulfillmentView view(PickupFulfillment fulfillment) {
        return new PickupFulfillmentView(fulfillment.publicId(), fulfillment.order().paymentFacts().orderId(),
                fulfillment.branch().publicId(), fulfillment.location().publicId(), fulfillment.type(), fulfillment.status(),
                fulfillment.createdAt(), fulfillment.pickingStartedAt(), fulfillment.preparedAt(),
                fulfillment.handedOverAt(), fulfillment.dispatchedAt(), fulfillment.deliveredAt(),
                fulfillment.cancelledAt(), fulfillment.receiverName(), fulfillment.receiverPhone(),
                fulfillment.deliveryProvinceCode(), fulfillment.deliveryProvinceLabel(),
                fulfillment.deliveryDistrictCode(), fulfillment.deliveryDistrictLabel(),
                fulfillment.deliveryWardCode(), fulfillment.deliveryWardLabel(),
                fulfillment.deliveryAddressLine(), fulfillment.addressResolutionVersion(),
                fulfillment.deliveryAddress(), fulfillment.deliveryNote(), fulfillment.order().shippingFeeAmount());
    }

    private static void validateKey(String key) {
        if (key == null || key.isBlank() || key.length() > 128) {
            throw new IllegalArgumentException("Idempotency-Key must contain 1 to 128 characters");
        }
    }
}
