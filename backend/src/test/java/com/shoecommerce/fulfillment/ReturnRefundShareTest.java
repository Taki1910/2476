package com.shoecommerce.fulfillment;

import java.math.BigDecimal;
import java.util.List;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class ReturnRefundShareTest {
    @Test
    void recordsTheQuantityEvenWhenTheFirstShareRoundsToZero() {
        assertThat(ReturnRefundShare.assign(BigDecimal.ONE, 2, 0, 1)).isEqualByComparingTo("0");
        assertThat(ReturnRefundShare.assign(BigDecimal.ONE, 2, 1, 1)).isEqualByComparingTo("1");
    }

    @Test
    void immutableSharesSumToThePaidAmountInAnyExecutionOrder() {
        BigDecimal paid = new BigDecimal("100001");
        var first = ReturnRefundShare.assign(paid, 3, 0, 1);
        var second = ReturnRefundShare.assign(paid, 3, 1, 1);
        var third = ReturnRefundShare.assign(paid, 3, 2, 1);

        assertThat(List.of(first, second, third)).containsExactly(
                new BigDecimal("33333"), new BigDecimal("33334"), new BigDecimal("33334"));
        assertThat(third.add(second).add(first)).isEqualByComparingTo(paid);
    }

    @Test
    void rejectsQuantitiesOutsideTheOriginalOrderLine() {
        assertThatIllegalArgumentException().isThrownBy(() -> ReturnRefundShare.assign(BigDecimal.TEN, 2, 1, 2));
        assertThatIllegalArgumentException().isThrownBy(() -> ReturnRefundShare.assign(BigDecimal.TEN, 2, -1, 1));
    }
}
