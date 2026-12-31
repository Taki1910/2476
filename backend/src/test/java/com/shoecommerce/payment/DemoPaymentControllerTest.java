package com.shoecommerce.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.web.csrf.DefaultCsrfToken;

import com.shoecommerce.identity.AuthorizationPolicy;
import com.shoecommerce.identity.OwnershipPolicy;
import com.shoecommerce.identity.PermissionCode;
import com.shoecommerce.identity.SessionPrincipal;
import com.shoecommerce.platform.api.ResourceNotFoundException;

class DemoPaymentControllerTest {
    private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2026-09-04T05:00:00Z"), ZoneOffset.UTC);

    @Test
    void getConfirmPageRendersEscapedFormWithoutMutatingPaymentState() {
        PaymentAttemptRepository attempts = mock(PaymentAttemptRepository.class);
        AuthorizationPolicy authorization = mock(AuthorizationPolicy.class);
        OwnershipPolicy ownership = mock(OwnershipPolicy.class);
        VerifiedPaymentResultService results = mock(VerifiedPaymentResultService.class);
        DemoPaymentService service = new DemoPaymentService(attempts, authorization, ownership, results, FIXED_CLOCK);
        DemoPaymentController controller = new DemoPaymentController(service, "http://127.0.0.1:5173/payment/result");

        var response = controller.confirmPage("ref\"><script>alert(1)</script>",
                new DefaultCsrfToken("X-XSRF-TOKEN", "_csrf", "tok&1"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.TEXT_HTML);
        assertThat(response.getBody())
                .contains("method=\"post\"")
                .contains("action=\"/api/v1/payments/demo/complete\"")
                .contains("name=\"_csrf\"")
                .contains("value=\"tok&amp;1\"")
                .contains("ref&quot;&gt;&lt;script&gt;alert(1)&lt;/script&gt;")
                .doesNotContain("<script>");
        verifyNoInteractions(attempts, authorization, ownership, results);
    }

    @Test
    void postCompleteChecksPermissionAndRedirectsToConfiguredFrontendResultOrigin() {
        PaymentAttemptRepository attempts = mock(PaymentAttemptRepository.class);
        AuthorizationPolicy authorization = mock(AuthorizationPolicy.class);
        OwnershipPolicy ownership = mock(OwnershipPolicy.class);
        VerifiedPaymentResultService results = mock(VerifiedPaymentResultService.class);
        PaymentAttempt attempt = mock(PaymentAttempt.class);
        SessionPrincipal actor = mock(SessionPrincipal.class);
        UUID attemptId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        String reference = "demo-payment-reference";
        when(attempts.findByMerchantTransactionReference(reference)).thenReturn(Optional.of(attempt));
        when(attempt.ownerAccountPublicId()).thenReturn(ownerId);
        when(attempt.amount()).thenReturn(BigDecimal.valueOf(5270000));
        when(attempt.publicId()).thenReturn(attemptId);
        doNothing().when(ownership).requireOwnership(actor, ownerId);

        DemoPaymentService service = new DemoPaymentService(attempts, authorization, ownership, results, FIXED_CLOCK);
        var response = new DemoPaymentController(service,
                "http://127.0.0.1:5173/payment/result").complete(actor, reference);

        verify(authorization).requirePermission(actor, PermissionCode.PAYMENT_INITIATE);
        verify(results).apply(org.mockito.ArgumentMatchers.any());
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SEE_OTHER);
        assertThat(response.getHeaders().getLocation())
                .isEqualTo(URI.create("http://127.0.0.1:5173/payment/result?attemptId=" + attemptId));
    }

    @Test
    void completeThrowsNotFoundWhenReferenceDoesNotExist() {
        PaymentAttemptRepository attempts = mock(PaymentAttemptRepository.class);
        AuthorizationPolicy authorization = mock(AuthorizationPolicy.class);
        OwnershipPolicy ownership = mock(OwnershipPolicy.class);
        VerifiedPaymentResultService results = mock(VerifiedPaymentResultService.class);
        SessionPrincipal actor = mock(SessionPrincipal.class);
        when(attempts.findByMerchantTransactionReference("missing")).thenReturn(Optional.empty());

        DemoPaymentService service = new DemoPaymentService(attempts, authorization, ownership, results, FIXED_CLOCK);
        assertThatThrownBy(() -> service.complete(actor, "missing"))
                .isInstanceOfSatisfying(ResourceNotFoundException.class,
                        error -> assertThat(error.code()).isEqualTo("PAYMENT_ATTEMPT_NOT_FOUND"));
    }
}
