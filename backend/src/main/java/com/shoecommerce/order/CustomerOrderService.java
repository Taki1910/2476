package com.shoecommerce.order;

import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import com.shoecommerce.audit.AuditWriter;
import com.shoecommerce.branch.Location;
import com.shoecommerce.branch.LocationRepository;
import com.shoecommerce.catalog.ProductVariant;
import com.shoecommerce.catalog.ProductVariantRepository;
import com.shoecommerce.identity.AuthorizationPolicy;
import com.shoecommerce.identity.OwnershipPolicy;
import com.shoecommerce.identity.PermissionCode;
import com.shoecommerce.identity.SessionPrincipal;
import com.shoecommerce.identity.UserAccountRepository;
import com.shoecommerce.inventory.InventoryReservationService;
import com.shoecommerce.notification.NotificationIntents;
import com.shoecommerce.payment.PaymentAttemptService;
import com.shoecommerce.fulfillment.PickupPresentationService;
import com.shoecommerce.fulfillment.PickupFulfillment;
import com.shoecommerce.fulfillment.PickupFulfillmentService;
import com.shoecommerce.platform.api.BusinessConflictException;
import com.shoecommerce.platform.api.InvalidRequestException;
import com.shoecommerce.platform.api.ResourceNotFoundException;
import com.shoecommerce.pricing.PriceQuoteService;
import com.shoecommerce.pricing.CartQuoteService;
import com.shoecommerce.pricing.VariantPrice;
import com.shoecommerce.pricing.VariantPriceRepository;
import com.shoecommerce.promotion.PromotionService;
import com.shoecommerce.shipping.AddressResolver;

@Service
public class CustomerOrderService {
    private static final long MAX_CHECKOUT_QUANTITY = 10;
    private final CustomerOrderRepository orders;
    private final InventoryReservationService reservations;
    private final PaymentAttemptService payments;
    private final ProductVariantRepository variants;
    private final VariantPriceRepository prices;
    private final LocationRepository locations;
    private final AuthorizationPolicy authorization;
    private final OwnershipPolicy ownership;
    private final AuditWriter audit;
    private final Clock clock;
    private final PriceQuoteService priceQuotes;
    private final UserAccountRepository accounts;
    private final PickupPresentationService pickupPresentation;
    private final CartQuoteService cartQuotes;
    private final PickupFulfillmentService fulfillments;
    private final PromotionService promotions;
    private final AddressResolver addresses;
    private final TransactionTemplate transactions;
    private final TransactionTemplate reads;
    private final CheckoutHoldExpiryService expiry;
    private final NotificationIntents intents;

    public CustomerOrderService(CustomerOrderRepository orders, InventoryReservationService reservations, PaymentAttemptService payments,
            ProductVariantRepository variants, VariantPriceRepository prices, LocationRepository locations,
            AuthorizationPolicy authorization, OwnershipPolicy ownership, AuditWriter audit, Clock clock,
            PriceQuoteService priceQuotes, UserAccountRepository accounts, PickupPresentationService pickupPresentation,
            CartQuoteService cartQuotes, PickupFulfillmentService fulfillments, PromotionService promotions,
            AddressResolver addresses, PlatformTransactionManager transactionManager, CheckoutHoldExpiryService expiry,
            NotificationIntents intents) {
        this.expiry = expiry;
        this.intents = intents;
        this.transactions = new TransactionTemplate(transactionManager);
        this.reads = new TransactionTemplate(transactionManager);
        this.reads.setReadOnly(true);
        this.orders = orders; this.reservations = reservations; this.payments = payments; this.variants = variants; this.prices = prices;
        this.locations = locations; this.authorization = authorization; this.ownership = ownership; this.audit = audit; this.clock = clock;
        this.priceQuotes = priceQuotes; this.accounts = accounts;
        this.pickupPresentation = pickupPresentation;
        this.cartQuotes = cartQuotes;
        this.fulfillments = fulfillments;
        this.promotions=promotions;
        this.addresses=addresses;
    }

    public OrderView checkoutCart(SessionPrincipal actor, UUID quoteId, List<CartQuoteService.LineRequest> requested,
            String idempotencyKey) {
        return checkoutCart(actor, quoteId, requested,
                new FulfillmentRequest(PickupFulfillment.Type.PICKUP, null, null), idempotencyKey);
    }

    public OrderView checkoutCart(SessionPrincipal actor, UUID quoteId, List<CartQuoteService.LineRequest> requested,
            FulfillmentRequest fulfillmentRequest, String idempotencyKey) {
        return checkoutCart(actor, quoteId, requested, fulfillmentRequest, idempotencyKey, OnlinePaymentMethod.VNPAY);
    }

    public OrderView checkoutCart(SessionPrincipal actor, UUID quoteId, List<CartQuoteService.LineRequest> requested,
            FulfillmentRequest fulfillmentRequest, String idempotencyKey, OnlinePaymentMethod method) {
        authorization.requirePermission(actor, PermissionCode.ORDER_PLACE);
        authorization.requirePermission(actor, PermissionCode.CHECKOUT_RESERVE);
        var demand = CartQuoteService.normalize(requested);
        if (quoteId == null) throw new InvalidRequestException("INVALID_CHECKOUT_REQUEST", "A cart quote is required.");
        String key = validateCheckoutKey(idempotencyKey);
        OrderView replay = transactions.execute(status -> orders
                .findByOwnerAccountPublicIdAndCheckoutIdempotencyKey(actor.publicId(), key)
                .map(order -> checkedCartReplay(actor, quoteId, demand, fulfillmentRequest, method, order))
                .orElse(null));
        if (replay != null) return replay;

        FulfillmentIntent intent = fulfillmentIntent(fulfillmentRequest, null);
        if (method != OnlinePaymentMethod.VNPAY) expiry.expirePickupsForOwner(actor.publicId());
        cartQuotes.expireRequestedHolds(demand);
        return transactions.execute(status -> placeCartOrder(actor, quoteId, demand, fulfillmentRequest, intent, key, method));
    }

    private OrderView placeCartOrder(SessionPrincipal actor, UUID quoteId, List<CartQuoteService.LineRequest> demand,
            FulfillmentRequest request, FulfillmentIntent intent, String key, OnlinePaymentMethod method) {
        accounts.findByPublicIdForUpdate(actor.publicId()).orElseThrow(() -> new IllegalStateException("Checkout account not found"));
        var replay = orders.findByOwnerAccountPublicIdAndCheckoutIdempotencyKey(actor.publicId(), key);
        if (replay.isPresent()) return checkedCartReplay(actor, quoteId, demand, request, method, replay.get());
        // Count under the account lock before quote revalidation locks voucher usage.
        long unpaid = method == OnlinePaymentMethod.VNPAY ? 0 : orders.countPendingCash(actor.publicId());
        String fingerprint = cartFingerprint(actor, quoteId, demand, intent);
        var checkout = cartQuotes.checkoutQuote(actor, quoteId, demand);
        if (orders.existsByCartQuotePublicId(quoteId)) throw new BusinessConflictException("PRICE_QUOTE_CONSUMED", "This price quote has already created an order.");
        var quote = checkout.quote();
        method.validateCheckout(intent.type(), quote.totalAmount(), unpaid);
        List<InventoryReservationService.Demand> stockDemand = new java.util.ArrayList<>();
        for (int i = 0; i < quote.items().size(); i++) {
            stockDemand.add(new InventoryReservationService.Demand(checkout.variants().get(i), quote.items().get(i).quantity()));
        }
        Instant now = clock.instant();
        if (!quote.fulfillmentType().equals(intent.type().name())
                || (intent.type()==PickupFulfillment.Type.DELIVERY
                && (!java.util.Objects.equals(quote.destinationProvinceCode(), intent.delivery().provinceCode())
                || !java.util.Objects.equals(quote.destinationDistrictCode(), intent.delivery().districtCode())
                || !java.util.Objects.equals(quote.destinationWardCode(), intent.delivery().wardCode())))) {
            throw new BusinessConflictException("CART_QUOTE_MISMATCH", "Fulfillment changed. Review a new quote before checkout.");
        }
        UUID exactLocation = intent.type()==PickupFulfillment.Type.DELIVERY ? quote.originLocationId() : intent.pickupLocationId();
        List<InventoryReservationService.Adoption> adoptions;
        try {
            adoptions = switch (method) {
                case VNPAY -> reservations.reserveCartForCheckout(actor, stockDemand, now, exactLocation);
                case COD -> reservations.reserveForCod(actor, stockDemand, now, exactLocation);
                case PAY_AT_PICKUP -> reservations.reserveForPayAtPickup(actor, stockDemand, now, exactLocation);
            };
        } catch (BusinessConflictException conflict) {
            if(intent.type()==PickupFulfillment.Type.DELIVERY && ("PICKUP_LOCATION_UNAVAILABLE".equals(conflict.code())||"INSUFFICIENT_STOCK".equals(conflict.code())))
                throw new BusinessConflictException("SHIPPING_QUOTE_STALE","Stock or delivery pricing changed. Request a fresh quote.");
            throw conflict;
        }
        List<CustomerOrder.ItemFacts> lines = new java.util.ArrayList<>();
        for (var line : quote.items()) {
            var adoption = adoptions.stream().filter(value -> value.variantId().equals(line.variantId())).findFirst().orElseThrow();
            lines.add(new CustomerOrder.ItemFacts(null, adoption.reservationId(), line.variantId(), adoption.locationId(),
                    line.quantity(), line.sku(), line.size(), line.color(), line.unitPriceAmount(), line.totalAmount()));
        }
        CustomerOrder order = orders.saveAndFlush(CustomerOrder.createCart(actor.publicId(), adoptions.getFirst().branchId(), quoteId,
                key, fingerprint, lines, quote.items().stream().map(CartQuoteService.LineView::priceVersionId).toList(),
                quote.merchandiseAmount(),quote.merchandiseDiscountAmount(), quote.shippingFeeAmount(),quote.shippingDiscountAmount(), checkout.shippingRuleId(), quote.shippingZoneCode(),
                quote.originLocationId(), quote.originBranchId(), quote.destinationProvinceCode(), quote.destinationDistrictCode(),
                quote.destinationWardCode(),
                quote.quotedAt(), now, method));
        promotions.storeOrder(order.publicId(),actor.publicId(),reservations.expiryForOrder(adoptions.getFirst().reservationId()),
                checkout.promotionEvaluation(),order.items().stream().collect(java.util.stream.Collectors.toMap(OrderItem::variantPublicId,OrderItem::publicId)));
        Location location = locations.findByPublicId(adoptions.getFirst().locationId()).orElseThrow();
        fulfillments.createIntent(actor, order, location, intent.type(), intent.delivery(), now);
        audit.append(actor, "ORDER_CREATED", "ORDER", order.publicId(), location.branchId(), location.id(),
                Map.of("cartQuoteId", quoteId, "itemCount", lines.size(), "totalAmount", order.totalAmount(), "currency", "VND",
                        "reservationIds", order.paymentFacts().reservationIds(), "fulfillmentType", intent.type().name(),
                        "paymentMethod", method.name()));
        intents.record(order.publicId(), "ORDER_CONFIRMED", order.publicId());
        return view(order);
    }

    private String cartFingerprint(SessionPrincipal actor, UUID quoteId, List<CartQuoteService.LineRequest> demand,
            FulfillmentIntent intent) {
        return CartQuoteService.fingerprint(quoteId, demand, intent.fingerprint(),
                promotions.quoteVoucherFingerprint(actor.publicId(), quoteId));
    }

    private OrderView checkedCartReplay(SessionPrincipal actor, UUID quoteId, List<CartQuoteService.LineRequest> demand,
            FulfillmentRequest request, OnlinePaymentMethod method, CustomerOrder order) {
        if (!quoteId.equals(order.cartQuotePublicId()) || method != order.onlinePaymentMethod()) throw checkoutKeyConflict();
        OrderView existing = view(order);
        String fingerprint = cartFingerprint(actor, quoteId, demand, fulfillmentIntent(request, existing));
        if (!fingerprint.equals(order.checkoutFingerprint())) throw checkoutKeyConflict();
        return existing;
    }

    public OrderView checkout(SessionPrincipal actor, UUID quoteId, String idempotencyKey) {
        return checkout(actor, quoteId, 1, idempotencyKey);
    }

    public OrderView checkout(SessionPrincipal actor, UUID quoteId, long quantity, String idempotencyKey) {
        authorization.requirePermission(actor, PermissionCode.ORDER_PLACE);
        authorization.requirePermission(actor, PermissionCode.CHECKOUT_RESERVE);
        if (quoteId == null) throw new InvalidRequestException("INVALID_CHECKOUT_REQUEST", "A price quote is required.");
        if (quantity <= 0 || quantity > MAX_CHECKOUT_QUANTITY) {
            throw new InvalidRequestException("INVALID_CHECKOUT_QUANTITY", "Quantity must be between 1 and 10.");
        }
        String key = validateCheckoutKey(idempotencyKey);
        OrderView replay = transactions.execute(status -> replaySingleOrder(actor, quoteId, quantity, key));
        if (replay != null) return replay;

        priceQuotes.expireOwnedQuoteHolds(actor, quoteId);
        return transactions.execute(status -> placeSingleOrder(actor, quoteId, quantity, key));
    }

    private OrderView placeSingleOrder(SessionPrincipal actor, UUID quoteId, long quantity, String key) {
        // ponytail: a customer-row lock serializes that customer's checkout keys; split to a dedicated claim table only if per-customer checkout throughput demands it.
        accounts.findByPublicIdForUpdate(actor.publicId()).orElseThrow(() -> new IllegalStateException("Checkout account not found"));
        OrderView replay = replaySingleOrder(actor, quoteId, quantity, key);
        if (replay != null) return replay;

        PriceQuoteService.CheckoutQuote quote = priceQuotes.checkoutQuote(actor, quoteId);
        if (orders.existsByPriceQuotePublicId(quoteId)) {
            throw new BusinessConflictException("PRICE_QUOTE_CONSUMED", "This price quote has already created an order.");
        }
        ProductVariant variant = quote.variant();
        checkedTotal(quote.amount(), quantity);
        InventoryReservationService.Adoption adoption = reservations.reserveForCheckout(actor, variant, quantity);
        CustomerOrder order = orders.save(CustomerOrder.createCheckout(actor.publicId(), adoption.branchId(),
                adoption.reservationId(), quote.quoteId(), key, quote.priceVersionId(), variant.publicId(),
                adoption.locationId(), variant.sku(), variant.size(), quantity, quote.amount(), clock.instant()));
        Location location = locations.findByPublicId(adoption.locationId()).orElseThrow(() -> new IllegalStateException("Order location not found"));
        audit.append(actor, "ORDER_CREATED", "ORDER", order.publicId(), location.branchId(), location.id(),
                Map.of("reservationId", adoption.reservationId(), "quoteId", quote.quoteId(),
                        "priceVersionId", quote.priceVersionId(), "unitPrice", quote.amount(), "quantity", quantity, "currency", quote.currency()));
        intents.record(order.publicId(), "ORDER_CONFIRMED", order.publicId());
        return view(order);
    }

    private OrderView replaySingleOrder(SessionPrincipal actor, UUID quoteId, long quantity, String key) {
        var replay = orders.findByOwnerAccountPublicIdAndCheckoutIdempotencyKey(actor.publicId(), key).orElse(null);
        if (replay == null) return null;
        if (!quoteId.equals(replay.priceQuotePublicId()) || replay.item().quantity() != quantity) {
            throw checkoutKeyConflict();
        }
        return view(replay);
    }

    private static String validateCheckoutKey(String idempotencyKey) {
        String key = idempotencyKey == null ? "" : idempotencyKey.trim();
        if (key.isEmpty() || key.length() > 128) {
            throw new InvalidRequestException("INVALID_IDEMPOTENCY_KEY", "Idempotency-Key must contain 1 to 128 characters.");
        }
        return key;
    }

    private static BusinessConflictException checkoutKeyConflict() {
        return new BusinessConflictException("IDEMPOTENCY_KEY_CONFLICT",
                "This idempotency key was already used for a different checkout request.");
    }

    @Transactional
    public OrderView create(SessionPrincipal actor, UUID reservationId) {
        authorization.requirePermission(actor, PermissionCode.ORDER_PLACE);
        InventoryReservationService.Adoption adoption = reservations.adoptForOrder(actor, reservationId);
        ProductVariant variant = variants.findByPublicId(adoption.variantId()).orElseThrow(() -> new IllegalArgumentException("Variant not found"));
        if (!variant.published()) throw new IllegalStateException("Variant is not published");
        VariantPrice price = prices.findByVariant(variant).filter(candidate -> candidate.amount() > 0).orElseThrow(() -> new IllegalStateException("Variant has no valid current price"));
        checkedTotal(price.amount(), adoption.quantity());
        Location location = locations.findByPublicId(adoption.locationId()).filter(Location::enabled).orElseThrow(() -> new IllegalStateException("Location is not enabled"));
        CustomerOrder order = orders.save(CustomerOrder.create(actor.publicId(), adoption.branchId(), adoption.reservationId(), adoption.variantId(), adoption.locationId(), adoption.quantity(), price.amount(), clock.instant()));
        audit.append(actor, "ORDER_CREATED", "ORDER", order.publicId(), location.branchId(), location.id(), Map.of("reservationId", reservationId, "unitPrice", price.amount(), "quantity", adoption.quantity(), "currency", "VND"));
        intents.record(order.publicId(), "ORDER_CONFIRMED", order.publicId());
        return view(order);
    }

    public OrderView readOwn(SessionPrincipal actor, UUID orderId) {
        authorization.requirePermission(actor, PermissionCode.ORDER_PLACE);
        expiry.expirePickupsForOwner(actor.publicId());
        return reads.execute(status -> {
            CustomerOrder order = order(orderId);
            ownership.requireOwnership(actor, order.ownerAccountPublicId());
            return view(order);
        });
    }

    public OrderPage readOwnOrders(SessionPrincipal actor, int page, int size) {
        authorization.requirePermission(actor, PermissionCode.ORDER_PLACE);
        if (page < 0 || size < 1 || size > 50) {
            throw new InvalidRequestException("INVALID_ORDER_PAGE", "Page must be non-negative and size must be between 1 and 50.");
        }
        expiry.expirePickupsForOwner(actor.publicId());
        return reads.execute(status -> {
            var results = orders.findByOwnerAccountPublicIdOrderByCreatedAtDesc(actor.publicId(), PageRequest.of(page, size));
            return new OrderPage(views(results.getContent()), page, size, results.hasNext());
        });
    }

    @Transactional
    public OrderView cancelOwn(SessionPrincipal actor, UUID orderId) {
        authorization.requirePermission(actor, PermissionCode.ORDER_PLACE);
        CustomerOrder order = orders.findLockedByPublicId(orderId).orElseThrow(() -> new ResourceNotFoundException("ORDER_NOT_FOUND", "Order not found."));
        ownership.requireOwnership(actor, order.ownerAccountPublicId());
        if (order.cancelled()) return view(order);
        if (!order.pendingPayment()) throw new BusinessConflictException("Paid Order cannot be cancelled without a refund policy");
        if (order.allowsVnPay()) payments.cancelPendingForOwnedOrder(actor, order.publicId());
        else fulfillments.cancelUnpaid(order, clock.instant());
        promotions.lockUsage(order.publicId());
        promotions.release(order.publicId(),clock.instant());
        reservations.releaseAdoptedForCancelledOrder(actor, order.paymentFacts().reservationIds());
        order.cancel(clock.instant());
        Location location = locations.findByPublicId(order.paymentFacts().locationId()).orElseThrow(() -> new IllegalStateException("Order location not found"));
        audit.append(actor, "ORDER_CANCELLED", "ORDER", order.publicId(), location.branchId(), location.id(), Map.of("reservationIds", order.paymentFacts().reservationIds()));
        intents.record(order.publicId(), "ORDER_CANCELLED", order.publicId());
        return view(order);
    }

    private CustomerOrder order(UUID id) { return orders.findByPublicId(id).orElseThrow(() -> new ResourceNotFoundException("ORDER_NOT_FOUND", "Order not found.")); }
    private static void checkedTotal(long unitPrice, long quantity) {
        try {
            long total = Math.multiplyExact(unitPrice, quantity);
            if (total > CartQuoteService.MAX_TOTAL_AMOUNT) throw new IllegalArgumentException("Order total exceeds supported range");
        } catch (ArithmeticException exception) { throw new IllegalArgumentException("Order total exceeds supported range", exception); }
    }
    private List<OrderView> views(List<CustomerOrder> pageOrders) {
        if (pageOrders.isEmpty()) return List.of();
        List<UUID> orderIds = pageOrders.stream().map(CustomerOrder::publicId).toList();
        Map<UUID, CustomerOrder> hydratedById = orders.findWithItemsByPublicIdIn(orderIds).stream()
                .collect(Collectors.toMap(CustomerOrder::publicId, Function.identity(), (left, right) -> left));
        List<CustomerOrder> hydratedOrders = orderIds.stream().map(id -> hydratedById.getOrDefault(id, null))
                .filter(java.util.Objects::nonNull).toList();

        List<UUID> locationIds = hydratedOrders.stream()
                .map(order -> order.items().getFirst().locationPublicId()).distinct().toList();
        Map<UUID, Location> locationsById = locationIds.isEmpty() ? Map.of()
                : locations.findByPublicIdIn(locationIds).stream()
                        .collect(Collectors.toMap(Location::publicId, Function.identity(), (left, right) -> left));

        List<UUID> variantIds = hydratedOrders.stream()
                .flatMap(order -> order.items().stream())
                .map(OrderItem::variantPublicId).distinct().toList();
        Map<UUID, String> productNames = productNames(variantIds);

        List<UUID> reservationIds = hydratedOrders.stream()
                .map(order -> order.items().getFirst().reservationPublicId())
                .filter(java.util.Objects::nonNull).distinct().toList();
        Map<UUID, Instant> expiriesByReservation = reservations.expiriesForOrders(reservationIds);
        Map<UUID, PickupPresentationService.Presentation> presentationsByOrder = pickupPresentation.forOrders(hydratedOrders);
        Map<UUID, List<PromotionService.OrderAdjustment>> adjustmentsByOrder = promotions.orderAdjustmentsByOrders(orderIds);

        return hydratedOrders.stream().map(order -> {
            Location location = locationsById.get(order.items().getFirst().locationPublicId());
            if (location == null) throw new IllegalStateException("Order location not found");
            PickupPresentationService.Presentation pickup = presentationsByOrder.get(order.publicId());
            UUID reservationId = order.items().getFirst().reservationPublicId();
            Instant expiry = reservationId == null ? null : expiriesByReservation.get(reservationId);
            List<PromotionService.OrderAdjustment> orderAdjustments = adjustmentsByOrder.getOrDefault(order.publicId(), List.of());
            return buildOrderView(order, location, productNames, pickup, expiry, orderAdjustments);
        }).toList();
    }

    private OrderView view(CustomerOrder order) {
        var items = order.items();
        Location location = locations.findByPublicId(items.getFirst().locationPublicId())
                .orElseThrow(() -> new IllegalStateException("Order location not found"));
        List<UUID> variantIds = items.stream().map(OrderItem::variantPublicId).distinct().toList();
        Map<UUID, String> productNames = productNames(variantIds);
        var pickup = pickupPresentation.forOrder(order);
        UUID reservationId = items.getFirst().reservationPublicId();
        Instant expiry = reservationId == null ? null : reservations.expiryForOrder(reservationId);
        var adjustments = promotions.orderAdjustments(order.publicId());
        return buildOrderView(order, location, productNames, pickup, expiry, adjustments);
    }

    private Map<UUID, String> productNames(List<UUID> variantIds) {
        Map<UUID, String> names = new HashMap<>();
        // Keep each statement below SQL Server's parameter limit, including Hibernate's IN-list padding.
        for (int start = 0; start < variantIds.size(); start += 1000) {
            var batch = variantIds.subList(start, Math.min(start + 1000, variantIds.size()));
            variants.findAllWithProductByPublicId(batch)
                    .forEach(variant -> names.putIfAbsent(variant.publicId(), variant.product().name()));
        }
        return names;
    }

    private OrderView buildOrderView(CustomerOrder order, Location location, Map<UUID, String> productNames,
            PickupPresentationService.Presentation pickup, Instant reservationExpiresAt,
            List<PromotionService.OrderAdjustment> adjustments) {
        var items = order.items();
        OrderItem single = items.size() == 1 ? items.getFirst() : null;
        return new OrderView(order.publicId(), orderReference(order.publicId()), single == null ? null : single.reservationPublicId(), reservationExpiresAt,
                order.priceQuotePublicId(), single == null ? null : single.priceVersionPublicId(), order.ownerAccountPublicId(),
                order.responsibleBranchPublicId(), order.status(), order.onlinePaymentMethod(), order.createdAt(), order.cancelledAt(), order.paidAt(),
                single == null ? null : single.variantPublicId(), single == null ? null : single.skuSnapshot(),
                single == null ? null : single.sizeSnapshot(), location.publicId(), location.code(), location.name(),
                items.stream().mapToLong(OrderItem::quantity).sum(), single == null ? null : single.unitPriceAmount(), order.currency(), order.totalAmount(),
                pickup.customerStatus(), pickup.fulfillmentStatus(), pickup.financialVoidStatus(), pickup.cancellationEligible(),
                order.cartQuotePublicId(), items.size(), items.stream().map(item -> new OrderLine(item.publicId(), item.reservationPublicId(),
                    item.priceVersionPublicId(), item.variantPublicId(), item.skuSnapshot(), item.sizeSnapshot(), item.colorSnapshot(),
                    item.locationPublicId(), item.quantity(), item.unitPriceAmount(), item.totalAmount(),
                    productNames.get(item.variantPublicId()))).toList(),
                pickup.fulfillmentType(), pickup.acceptedAt(), pickup.readyAt(), pickup.handedOverAt(),
                pickup.dispatchedAt(), pickup.deliveredAt(), pickup.fulfillmentCancelledAt(), pickup.receiverName(),
                pickup.receiverPhone(), pickup.deliveryProvinceCode(), pickup.deliveryProvinceLabel(),
                pickup.deliveryDistrictCode(), pickup.deliveryDistrictLabel(), pickup.deliveryWardCode(), pickup.deliveryWardLabel(),
                pickup.deliveryAddressLine(), pickup.addressResolutionVersion(), pickup.deliveryAddress(), pickup.deliveryNote(),
                order.merchandiseAmount(),order.merchandiseDiscountAmount(), order.shippingFeeAmount(),order.shippingDiscountAmount(),
                adjustments.stream().map(a->new PromotionView(a.familyId(),a.revisionId(),a.revision(),a.name(),a.effectType(),a.layer(),
                    a.qualifyingBaseAmount(),a.percentageValue(),a.fixedAmount(),a.appliedAmount(),a.appliedAt(),a.acquisitionMode(),a.maskedCode(),a.claimId(),
                    a.allocations().stream().map(x->new PromotionAllocationView(x.variantId(),x.layer(),x.appliedAmount())).toList())).toList());
    }
    public record OrderView(UUID id, String orderReference, UUID reservationId, Instant reservationExpiresAt, UUID priceQuoteId, UUID priceVersionId,
            UUID ownerAccountId, UUID responsibleBranchId, String status, OnlinePaymentMethod paymentMethod, Instant createdAt, Instant cancelledAt,
            Instant paidAt, UUID variantId, String sku, String size, UUID locationId, String locationCode,
            String locationName, long quantity,
            Long unitPriceAmount, String currency, long totalAmount, String pickupStatus, String fulfillmentStatus,
            String financialVoidStatus, boolean cancellationEligible, UUID cartQuoteId, int itemCount,
            List<OrderLine> items, String fulfillmentType, Instant acceptedAt, Instant readyAt,
            Instant handedOverAt, Instant dispatchedAt, Instant deliveredAt, Instant fulfillmentCancelledAt,
            String receiverName, String receiverPhone, String deliveryProvinceCode, String deliveryProvinceLabel,
            String deliveryDistrictCode, String deliveryDistrictLabel, String deliveryWardCode,
            String deliveryWardLabel, String deliveryAddressLine, String addressResolutionVersion,
            String deliveryAddress, String deliveryNote,
            long merchandiseAmount,long merchandiseDiscountAmount, long deliveryFeeAmount,long shippingDiscountAmount,List<PromotionView> adjustments) { }

    public record PromotionView(UUID familyId,UUID revisionId,int revision,String name,String effectType,String layer,long qualifyingBaseAmount,
            java.math.BigDecimal percentageValue,Long fixedAmount,long amount,Instant appliedAt,String acquisitionMode,String maskedCode,
            UUID claimId,List<PromotionAllocationView> allocations){}
    public record PromotionAllocationView(UUID variantId,String layer,long appliedAmount){}

    public record OrderLine(UUID id, UUID reservationId, UUID priceVersionId, UUID variantId, String sku,
            String size, String color, UUID locationId, long quantity, long unitPriceAmount, long totalAmount,
            String productName) { }

    public record OrderPage(List<OrderView> items, int page, int size, boolean hasNext) { }

    public record FulfillmentRequest(@jakarta.validation.constraints.NotNull PickupFulfillment.Type type,
            UUID pickupLocationId, @jakarta.validation.Valid DeliveryRequest delivery) { }
    public record DeliveryRequest(
            @jakarta.validation.constraints.Size(max = 120) String receiverName,
            @jakarta.validation.constraints.Size(max = 32) String receiverPhone,
            @jakarta.validation.constraints.Size(max = 32) String provinceCode,
            @jakarta.validation.constraints.Size(max = 32) String districtCode,
            @jakarta.validation.constraints.Size(max = 32) String wardCode,
            @jakarta.validation.constraints.Size(max = 240) String addressLine,
            @jakarta.validation.constraints.Size(max = 500) String note) { }
    private record FulfillmentIntent(PickupFulfillment.Type type, UUID pickupLocationId,
            PickupFulfillment.DeliveryDetails delivery) {
        String fingerprint() {
            if (type == PickupFulfillment.Type.PICKUP) return "PICKUP|" + pickupLocationId;
            return "DELIVERY|" + delivery.receiverName() + "|" + delivery.receiverPhone() + "|"
                    + delivery.provinceCode()+"|"+delivery.districtCode()+"|"+delivery.wardCode()+"|"
                    + delivery.addressLine()+"|"+delivery.addressResolutionVersion()+"|"
                    + (delivery.note() == null ? "" : delivery.note());
        }
    }

    private FulfillmentIntent fulfillmentIntent(FulfillmentRequest request, OrderView existing) {
        if (request == null || request.type() == null) {
            throw new InvalidRequestException("INVALID_FULFILLMENT", "Choose pickup or delivery.");
        }
        if (existing != null && existing.fulfillmentType() != null
                && !request.type().name().equals(existing.fulfillmentType())) throw checkoutKeyConflict();
        try {
            if (request.type() == PickupFulfillment.Type.PICKUP) {
                if (request.delivery() != null) {
                    throw new IllegalArgumentException("Pickup cannot include a delivery address");
                }
                return new FulfillmentIntent(request.type(), request.pickupLocationId(), null);
            }
            if (request.pickupLocationId() != null || request.delivery() == null) {
                throw new IllegalArgumentException("Delivery requires receiver details and no pickup location");
            }
            DeliveryRequest delivery = request.delivery();
            String receiverName = deliveryField(delivery.receiverName(), 120, "receiverName", "Enter the receiver name.");
            String receiverPhone = deliveryField(delivery.receiverPhone(), 32, "receiverPhone", "Enter a valid receiver phone.");
            if (receiverPhone.length() < 8 || !receiverPhone.matches("[0-9+(). -]+")) {
                throw new InvalidRequestException("DELIVERY_RECEIVER_INVALID", "Enter a valid receiver phone.",
                        "receiverPhone", "INVALID");
            }
            String note = delivery.note() == null || delivery.note().isBlank() ? null : delivery.note().trim();
            if (note != null && note.length() > 500) {
                throw new InvalidRequestException("DELIVERY_NOTE_INVALID", "Enter a shorter delivery note.",
                        "note", "INVALID");
            }
            var resolved = existing != null && "DELIVERY".equals(existing.fulfillmentType())
                    && existing.addressResolutionVersion() != null
                    ? replayAddress(existing, delivery)
                    : addresses.resolve(delivery.provinceCode(), delivery.districtCode(), delivery.wardCode(),
                            delivery.addressLine());
            return new FulfillmentIntent(request.type(), null, new PickupFulfillment.DeliveryDetails(
                    receiverName, receiverPhone, resolved.provinceCode(), resolved.provinceLabel(),
                    resolved.districtCode(), resolved.districtLabel(), resolved.wardCode(), resolved.wardLabel(),
                    resolved.addressLine(), resolved.canonicalAddress(), resolved.datasetVersion(), note));
        } catch (InvalidRequestException invalid) {
            throw invalid;
        } catch (IllegalArgumentException invalid) {
            throw new InvalidRequestException("INVALID_FULFILLMENT", invalid.getMessage());
        }
    }

    private static AddressResolver.ResolvedAddress replayAddress(OrderView existing, DeliveryRequest request) {
        if (!matchesAddressCode(existing.deliveryProvinceCode(), request.provinceCode())
                || !matchesAddressCode(existing.deliveryDistrictCode(), request.districtCode())
                || !matchesAddressCode(existing.deliveryWardCode(), request.wardCode())
                || request.addressLine() == null || !request.addressLine().trim().equals(existing.deliveryAddressLine())) {
            throw checkoutKeyConflict();
        }
        return new AddressResolver.ResolvedAddress(existing.deliveryProvinceCode(),
                existing.deliveryProvinceLabel(), existing.deliveryDistrictCode(), existing.deliveryDistrictLabel(),
                existing.deliveryWardCode(), existing.deliveryWardLabel(), existing.deliveryAddressLine(),
                existing.deliveryAddress(), existing.addressResolutionVersion());
    }

    private static boolean matchesAddressCode(String stored, String supplied) {
        return stored != null && supplied != null && stored.equalsIgnoreCase(supplied.trim());
    }

    private static String deliveryField(String value, int max, String field, String message) {
        if (value == null || value.isBlank() || value.trim().length() > max) {
            throw new InvalidRequestException("DELIVERY_RECEIVER_INVALID", message, field, "INVALID");
        }
        return value.trim();
    }

    private static String orderReference(UUID id) {
        return "SC-" + id.toString().substring(0, 8).toUpperCase(Locale.ROOT);
    }
}
