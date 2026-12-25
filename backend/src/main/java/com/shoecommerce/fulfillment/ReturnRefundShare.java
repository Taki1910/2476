package com.shoecommerce.fulfillment;

import java.math.BigDecimal;
import java.math.BigInteger;

/** Allocates a floor-difference share of the immutable net paid amount at inspection time. */
final class ReturnRefundShare {
    private ReturnRefundShare() { }

    static BigDecimal assign(BigDecimal netPaid, long ordered, long previouslyApproved, long newlyApproved) {
        BigInteger paid = netPaid.toBigIntegerExact();
        if (paid.signum() < 0 || ordered <= 0 || previouslyApproved < 0 || previouslyApproved > ordered
                || newlyApproved < 0 || newlyApproved > ordered - previouslyApproved) {
            throw new IllegalArgumentException("Refund share exceeds the order item's quantity or paid amount.");
        }
        BigInteger units = BigInteger.valueOf(ordered);
        BigInteger cumulative = paid.multiply(BigInteger.valueOf(previouslyApproved + newlyApproved)).divide(units);
        BigInteger prior = paid.multiply(BigInteger.valueOf(previouslyApproved)).divide(units);
        return new BigDecimal(cumulative.subtract(prior));
    }
}
