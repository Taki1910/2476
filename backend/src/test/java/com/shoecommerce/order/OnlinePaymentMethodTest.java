package com.shoecommerce.order;

import static com.shoecommerce.fulfillment.PickupFulfillment.Type.*;
import static com.shoecommerce.order.OnlinePaymentMethod.*;
import static org.assertj.core.api.Assertions.*;

import org.junit.jupiter.api.Test;

import com.shoecommerce.platform.api.BusinessConflictException;
import com.shoecommerce.platform.api.InvalidRequestException;

class OnlinePaymentMethodTest {
    @Test void onlyPrepaidCartOrdersAllowVnPay() {
        var id = java.util.UUID.randomUUID();
        var line = new CustomerOrder.ItemFacts(null, id, id, id, 1, "SKU", "42", "Black", 100000, 100000);
        var now = java.time.Instant.parse("2026-12-12T00:00:00Z");
        for (var method : OnlinePaymentMethod.values()) {
            var order = CustomerOrder.createCart(id, id, id, "checkout", "fingerprint",
                    java.util.List.of(line), java.util.List.of(id), 100000, 0, 0, 0,
                    method == COD ? id : null, null, null, null, null, null, null, now, now, method);
            assertThat(order.allowsVnPay()).isEqualTo(method == VNPAY);
        }
    }

    @Test void codCeilingIsInclusiveAndDoesNotCapPickup() {
        COD.validateCheckout(DELIVERY, 5_000_000, 1);
        assertThatThrownBy(() -> COD.validateCheckout(DELIVERY, 5_000_001, 0))
                .isInstanceOf(BusinessConflictException.class).hasFieldOrPropertyWithValue("code", "COD_AMOUNT_LIMIT");
        PAY_AT_PICKUP.validateCheckout(PICKUP, 5_000_001, 1);
    }

    @Test void cashRequiresMatchingFulfillment() {
        assertThatThrownBy(() -> COD.validateCheckout(PICKUP, 1, 0)).isInstanceOf(InvalidRequestException.class);
        assertThatThrownBy(() -> PAY_AT_PICKUP.validateCheckout(DELIVERY, 1, 0)).isInstanceOf(InvalidRequestException.class);
    }

    @Test void cashRejectsThirdUnpaidOrder() {
        assertThatThrownBy(() -> COD.validateCheckout(DELIVERY, 1, 2))
                .isInstanceOf(BusinessConflictException.class).hasFieldOrPropertyWithValue("code", "UNPAID_ORDER_LIMIT");
        assertThatThrownBy(() -> PAY_AT_PICKUP.validateCheckout(PICKUP, 1, 3))
                .isInstanceOf(BusinessConflictException.class);
    }
}
