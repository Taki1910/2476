package com.shoecommerce.shipping;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import com.shoecommerce.audit.AuditWriter;
import com.shoecommerce.identity.AuthorizationPolicy;
import com.shoecommerce.identity.SessionPrincipal;
import com.shoecommerce.platform.api.InvalidRequestException;
import com.shoecommerce.platform.api.ResourceNotFoundException;

class ShippingServiceTest {
    @Test
    void rejectsNonPositiveRevisionNumberAndExcessiveFeeAmount() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        AuthorizationPolicy authorization = mock(AuthorizationPolicy.class);
        AuditWriter audit = mock(AuditWriter.class);
        AddressResolver addresses = mock(AddressResolver.class);
        org.mockito.Mockito.when(addresses.districts("79")).thenReturn(List.of());
        Instant now = Instant.parse("2026-12-29T07:00:00Z");
        ShippingService service = new ShippingService(
                jdbc, authorization, audit, Clock.fixed(now, ZoneOffset.UTC), addresses);
        SessionPrincipal actor = mock(SessionPrincipal.class);

        ShippingService.Draft badRevision = new ShippingService.Draft(
                UUID.randomUUID(), 0, "GLOBAL", null, "79", null, "INTER_PROVINCE", 30_000L, 1, now, null);
        ShippingService.Draft excessiveFee = new ShippingService.Draft(
                UUID.randomUUID(), 1, "GLOBAL", null, "79", null, "INTER_PROVINCE", 100_000_001L, 1, now, null);

        for (ShippingService.Draft invalid : List.of(badRevision, excessiveFee)) {
            assertThatThrownBy(() -> service.createDraft(actor, invalid))
                    .isInstanceOfSatisfying(InvalidRequestException.class,
                            error -> assertThat(error.code()).isEqualTo("INVALID_SHIPPING_RULE"));
        }
        verifyNoInteractions(jdbc, audit);
    }

    @Test
    @SuppressWarnings("unchecked")
    void returnsInvalidRequestForMissingOriginScopeAndNotFoundForMissingRule() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        AuthorizationPolicy authorization = mock(AuthorizationPolicy.class);
        AuditWriter audit = mock(AuditWriter.class);
        AddressResolver addresses = mock(AddressResolver.class);
        Instant now = Instant.parse("2026-12-29T07:00:00Z");
        ShippingService service = new ShippingService(
                jdbc, authorization, audit, Clock.fixed(now, ZoneOffset.UTC), addresses);
        SessionPrincipal actor = mock(SessionPrincipal.class);

        ShippingService.Draft missingScope = new ShippingService.Draft(
                null, 1, null, null, "79", null, "INTER_PROVINCE", 30_000L, 1, now, null);
        assertThatThrownBy(() -> service.createDraft(actor, missingScope))
                .isInstanceOfSatisfying(InvalidRequestException.class,
                        error -> assertThat(error.code()).isEqualTo("INVALID_SHIPPING_RULE"));

        org.mockito.Mockito.when(jdbc.query(org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.any(org.springframework.jdbc.core.RowMapper.class),
                org.mockito.ArgumentMatchers.any(UUID.class))).thenReturn(List.of());
        assertThatThrownBy(() -> service.publish(actor, UUID.randomUUID()))
                .isInstanceOfSatisfying(ResourceNotFoundException.class,
                        error -> assertThat(error.code()).isEqualTo("SHIPPING_RULE_NOT_FOUND"));
    }
}
