package com.shoecommerce.payment;

import java.time.Clock;
import java.util.UUID;

import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import com.shoecommerce.identity.OwnershipPolicy;
import com.shoecommerce.identity.SessionPrincipal;

@Service
@Profile("demo")
final class DemoPaymentService {
    private final PaymentAttemptRepository attempts;
    private final OwnershipPolicy ownership;
    private final VerifiedPaymentResultService results;
    private final Clock clock;

    DemoPaymentService(PaymentAttemptRepository attempts, OwnershipPolicy ownership,
            VerifiedPaymentResultService results, Clock clock) {
        this.attempts = attempts;
        this.ownership = ownership;
        this.results = results;
        this.clock = clock;
    }

    UUID complete(SessionPrincipal actor, String reference) {
        PaymentAttempt attempt = attempts.findByMerchantTransactionReference(reference).orElseThrow();
        ownership.requireOwnership(actor, attempt.ownerAccountPublicId());
        results.apply(new PaymentProvider.VerifiedResult(reference, attempt.amount().longValueExact(),
                "D" + reference.substring(Math.max(0, reference.length() - 31)), "00", "00", clock.instant(), "demo"));
        return attempt.publicId();
    }
}
