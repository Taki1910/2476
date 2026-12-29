package com.shoecommerce.merchandising;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import com.shoecommerce.audit.AuditWriter;
import com.shoecommerce.identity.AuthorizationPolicy;
import com.shoecommerce.identity.SessionPrincipal;
import com.shoecommerce.platform.api.InvalidRequestException;

class ProductPresentationServiceTest {
    @Test
    void rejectsMissingOrNegativeEntityVersionWhenPublishing() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        AuthorizationPolicy authorization = mock(AuthorizationPolicy.class);
        AuditWriter audit = mock(AuditWriter.class);
        ProductPresentationService service = new ProductPresentationService(
                jdbc, authorization, audit, Clock.fixed(Instant.parse("2026-12-29T07:00:00Z"), ZoneOffset.UTC));
        SessionPrincipal actor = mock(SessionPrincipal.class);
        UUID productId = UUID.randomUUID();
        UUID draftId = UUID.randomUUID();

        for (Long badVersion : new Long[] { null, -1L }) {
            assertThatThrownBy(() -> service.publish(actor, productId,
                    new ProductPresentationService.PublishDraft(draftId, badVersion, null)))
                    .isInstanceOfSatisfying(InvalidRequestException.class,
                            error -> assertThat(error.code()).isEqualTo("PRODUCT_PRESENTATION_PUBLISH_VERSION_REQUIRED"));
        }
        verifyNoInteractions(jdbc, audit);
    }
}
