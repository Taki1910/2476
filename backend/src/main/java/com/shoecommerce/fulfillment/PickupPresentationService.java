package com.shoecommerce.fulfillment;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.shoecommerce.order.CustomerOrder;
import com.shoecommerce.payment.VoidService;

@Service
public class PickupPresentationService {
    private final PickupFulfillmentRepository fulfillments;
    private final VoidService voids;

    PickupPresentationService(PickupFulfillmentRepository fulfillments, VoidService voids) {
        this.fulfillments = fulfillments; this.voids = voids;
    }

    @Transactional(readOnly = true)
    public Presentation forOrder(CustomerOrder order) {
        PickupFulfillment fulfillment = fulfillments.findByOrder(order).orElse(null);
        VoidService.VoidView financial = voids.findByOrder(order.paymentFacts().orderId());
        return buildPresentation(order, fulfillment, financial);
    }

    @Transactional(readOnly = true)
    public Map<UUID, Presentation> forOrders(List<CustomerOrder> orders) {
        if (orders == null || orders.isEmpty()) return Map.of();
        Map<UUID, PickupFulfillment> fulfillmentByOrder = fulfillments.findByOrderIn(orders).stream()
                .collect(Collectors.toMap(f -> f.order().publicId(), f -> f, (left, right) -> left));
        List<UUID> orderIds = orders.stream().map(CustomerOrder::publicId).toList();
        Map<UUID, VoidService.VoidView> voidsByOrder = voids.findByOrders(orderIds);
        Map<UUID, Presentation> result = new LinkedHashMap<>();
        for (CustomerOrder order : orders) {
            result.put(order.publicId(), buildPresentation(
                    order,
                    fulfillmentByOrder.get(order.publicId()),
                    voidsByOrder.get(order.publicId())));
        }
        return Map.copyOf(result);
    }

    private Presentation buildPresentation(CustomerOrder order, PickupFulfillment fulfillment,
            VoidService.VoidView financial) {
        String fulfillmentStatus = fulfillment == null ? null : fulfillment.status();
        String fulfillmentType = fulfillment == null ? null : fulfillment.type();
        String voidStatus = financial == null ? null : financial.status();
        String customerStatus;
        if (fulfillment != null && fulfillment.handedOver()) customerStatus = "PICKED_UP";
        else if (fulfillment != null && fulfillment.delivered()) customerStatus = "DELIVERED";
        else if (fulfillment != null && fulfillment.dispatched()) customerStatus = "OUT_FOR_DELIVERY";
        else if (fulfillment != null && fulfillment.cancelled()) {
            customerStatus = !order.allowsVnPay() ? "CANCELLED" : switch (voidStatus == null ? "PROCESSING" : voidStatus) {
                case "SUCCEEDED" -> "CANCELLED_PAYMENT_REVERSED";
                case "FAILED_RETRYABLE" -> "CANCELLED_REVERSAL_FAILED";
                case "REVIEW_REQUIRED" -> "CANCELLED_REVERSAL_REVIEW";
                default -> "CANCELLATION_PROCESSING";
            };
        } else if (fulfillment != null && fulfillment.prepared()) {
            customerStatus = fulfillment.fulfillmentType() == PickupFulfillment.Type.PICKUP
                    ? "READY_FOR_PICKUP" : "READY_FOR_DISPATCH";
        }
        else if (order.paymentFacts().paid()) customerStatus = "PAID_WAITING_PREPARATION";
        else customerStatus = order.paymentStatus();
        boolean cancellable = (order.paymentFacts().paid() || (!order.allowsVnPay() && order.paymentFacts().pendingPayment()))
                && (fulfillment == null || (!fulfillment.handedOver() && !fulfillment.dispatched()));
        return new Presentation(customerStatus, fulfillmentType, fulfillmentStatus, voidStatus, cancellable,
                fulfillment == null ? null : fulfillment.pickingStartedAt(),
                fulfillment == null ? null : fulfillment.preparedAt(),
                fulfillment == null ? null : fulfillment.handedOverAt(),
                fulfillment == null ? null : fulfillment.dispatchedAt(),
                fulfillment == null ? null : fulfillment.deliveredAt(),
                fulfillment == null ? null : fulfillment.cancelledAt(),
                fulfillment == null ? null : fulfillment.receiverName(),
                fulfillment == null ? null : fulfillment.receiverPhone(),
                fulfillment == null ? null : fulfillment.deliveryProvinceCode(),
                fulfillment == null ? null : fulfillment.deliveryProvinceLabel(),
                fulfillment == null ? null : fulfillment.deliveryDistrictCode(),
                fulfillment == null ? null : fulfillment.deliveryDistrictLabel(),
                fulfillment == null ? null : fulfillment.deliveryWardCode(),
                fulfillment == null ? null : fulfillment.deliveryWardLabel(),
                fulfillment == null ? null : fulfillment.deliveryAddressLine(),
                fulfillment == null ? null : fulfillment.addressResolutionVersion(),
                fulfillment == null ? null : fulfillment.deliveryAddress(),
                fulfillment == null ? null : fulfillment.deliveryNote(),
                order.shippingFeeAmount());
    }

    public record Presentation(String customerStatus, String fulfillmentType, String fulfillmentStatus,
            String financialVoidStatus, boolean cancellationEligible, java.time.Instant acceptedAt,
            java.time.Instant readyAt, java.time.Instant handedOverAt, java.time.Instant dispatchedAt,
            java.time.Instant deliveredAt, java.time.Instant fulfillmentCancelledAt, String receiverName,
            String receiverPhone, String deliveryProvinceCode, String deliveryProvinceLabel,
            String deliveryDistrictCode, String deliveryDistrictLabel, String deliveryWardCode,
            String deliveryWardLabel, String deliveryAddressLine, String addressResolutionVersion,
            String deliveryAddress, String deliveryNote, long deliveryFeeAmount) { }
}
