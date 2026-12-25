package com.shoecommerce.order;

import com.shoecommerce.fulfillment.PickupFulfillment;
import com.shoecommerce.platform.api.BusinessConflictException;
import com.shoecommerce.platform.api.InvalidRequestException;

public enum OnlinePaymentMethod {
    VNPAY, COD, PAY_AT_PICKUP;

    void validateCheckout(PickupFulfillment.Type fulfillment, long payableVnd, long unpaidCount) {
        if (this == VNPAY) return;
        if (fulfillment != (this == COD ? PickupFulfillment.Type.DELIVERY : PickupFulfillment.Type.PICKUP)) {
            throw new InvalidRequestException("INVALID_PAYMENT_METHOD", "Payment method does not match fulfillment.");
        }
        if (this == COD && payableVnd > 5_000_000L) {
            throw new BusinessConflictException("COD_AMOUNT_LIMIT", "COD is limited to 5,000,000 VND.");
        }
        if (unpaidCount >= 2) {
            throw new BusinessConflictException("UNPAID_ORDER_LIMIT", "Two unpaid orders are already open.");
        }
    }
}
