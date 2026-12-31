package com.shoecommerce.payment;

import java.time.Clock;
import java.util.UUID;

import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import com.shoecommerce.identity.AuthorizationPolicy;
import com.shoecommerce.identity.OwnershipPolicy;
import com.shoecommerce.identity.PermissionCode;
import com.shoecommerce.identity.SessionPrincipal;
import com.shoecommerce.platform.api.ResourceNotFoundException;

@Service
@Profile("demo")
final class DemoPaymentService {
    private final PaymentAttemptRepository attempts;
    private final AuthorizationPolicy authorization;
    private final OwnershipPolicy ownership;
    private final VerifiedPaymentResultService results;
    private final Clock clock;

    DemoPaymentService(PaymentAttemptRepository attempts, AuthorizationPolicy authorization, OwnershipPolicy ownership,
            VerifiedPaymentResultService results, Clock clock) {
        this.attempts = attempts;
        this.authorization = authorization;
        this.ownership = ownership;
        this.results = results;
        this.clock = clock;
    }

    UUID complete(SessionPrincipal actor, String reference) {
        authorization.requirePermission(actor, PermissionCode.PAYMENT_INITIATE);
        PaymentAttempt attempt = attempts.findByMerchantTransactionReference(reference)
                .orElseThrow(() -> new ResourceNotFoundException("PAYMENT_ATTEMPT_NOT_FOUND", "Payment attempt not found."));
        ownership.requireOwnership(actor, attempt.ownerAccountPublicId());
        results.apply(new PaymentProvider.VerifiedResult(reference, attempt.amount().longValueExact(),
                "D" + reference.substring(Math.max(0, reference.length() - 31)), "00", "00", clock.instant(), "demo"));
        return attempt.publicId();
    }
}
