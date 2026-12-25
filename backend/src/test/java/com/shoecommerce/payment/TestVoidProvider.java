package com.shoecommerce.payment;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import com.shoecommerce.platform.api.BusinessConflictException;

@Component
@Profile("test")
public final class TestVoidProvider implements VoidProvider {
    private final AtomicReference<Outcome> next = new AtomicReference<>(Outcome.SUCCEEDED);
    private final AtomicBoolean failPreflight = new AtomicBoolean();
    private static final AtomicInteger calls = new AtomicInteger();

    @Override public Result reverse(Request request) {
        calls.incrementAndGet();
        // A test database may outlive the JVM and retain earlier transaction numbers.
        String transactionNo = Long.toUnsignedString(java.util.UUID.randomUUID().getMostSignificantBits());
        Outcome outcome = next.getAndSet(Outcome.SUCCEEDED);
        return new Result(outcome, request.requestReference(), "00",
                switch (outcome) {
                    case SUCCEEDED -> "00";
                    case DEFINITIVE_FAILED -> "02";
                    case UNKNOWN -> "05";
                    case REVIEW_REQUIRED -> "07";
                }, transactionNo, "0".repeat(64));
    }

    public void next(Outcome outcome) { next.set(outcome); }
    public void failNextPreflight() { failPreflight.set(true); }

    @Override
    public void validatePreconditions() {
        if (failPreflight.getAndSet(false)) {
            throw new BusinessConflictException("VNPAY_CONFIG_MISSING", "VNPAY reversal is not configured.");
        }
    }

    public int calls() { return calls.get(); }
}
