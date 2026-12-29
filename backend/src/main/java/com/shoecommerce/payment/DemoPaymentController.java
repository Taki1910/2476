package com.shoecommerce.payment;

import java.net.URI;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.shoecommerce.identity.SessionPrincipal;

@RestController
@Profile("demo")
final class DemoPaymentController {
    private final DemoPaymentService demoPayments;
    private final String frontendResultUrl;

    DemoPaymentController(DemoPaymentService demoPayments,
            @Value("${payment.vnpay.frontend-result-url:http://localhost:5173/payment/result}") String frontendResultUrl) {
        this.demoPayments = demoPayments;
        this.frontendResultUrl = frontendResultUrl;
    }

    @GetMapping("/api/v1/payments/demo/complete")
    ResponseEntity<Void> complete(@AuthenticationPrincipal SessionPrincipal actor, @RequestParam String reference) {
        UUID attemptId = demoPayments.complete(actor, reference);
        return ResponseEntity.status(HttpStatus.SEE_OTHER).header(HttpHeaders.LOCATION,
                URI.create(frontendResultUrl + "?attemptId=" + attemptId).toASCIIString()).build();
    }
}
