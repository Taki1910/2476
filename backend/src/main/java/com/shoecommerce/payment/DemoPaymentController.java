package com.shoecommerce.payment;

import java.net.URI;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.HtmlUtils;

import com.shoecommerce.identity.SessionPrincipal;
import com.shoecommerce.platform.api.InvalidRequestException;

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

    @GetMapping(value = "/api/v1/payments/demo/complete", produces = MediaType.TEXT_HTML_VALUE)
    ResponseEntity<String> confirmPage(@RequestParam String reference, CsrfToken csrfToken) {
        if (reference == null || reference.isBlank()) {
            throw new InvalidRequestException("INVALID_PAYMENT_REFERENCE", "Payment reference is required.");
        }
        String escapedRef = HtmlUtils.htmlEscape(reference);
        String csrfInput = csrfToken == null ? "" : """
                <input type="hidden" name="%s" value="%s" />
                """.formatted(HtmlUtils.htmlEscape(csrfToken.getParameterName()),
                HtmlUtils.htmlEscape(csrfToken.getToken()));
        String html = """
                <!doctype html>
                <html lang="en">
                <head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>Demo payment</title></head>
                <body>
                  <main>
                    <h1>Demo payment</h1>
                    <form method="post" action="/api/v1/payments/demo/complete">
                      <input type="hidden" name="reference" value="%s" />
                      %s
                      <button type="submit">Complete demo payment</button>
                    </form>
                  </main>
                </body>
                </html>
                """.formatted(escapedRef, csrfInput);
        return ResponseEntity.ok().contentType(MediaType.TEXT_HTML).body(html);
    }

    @PostMapping("/api/v1/payments/demo/complete")
    ResponseEntity<Void> complete(@AuthenticationPrincipal SessionPrincipal actor, @RequestParam String reference) {
        UUID attemptId = demoPayments.complete(actor, reference);
        return ResponseEntity.status(HttpStatus.SEE_OTHER).header(HttpHeaders.LOCATION,
                URI.create(frontendResultUrl + "?attemptId=" + attemptId).toASCIIString()).build();
    }
}
