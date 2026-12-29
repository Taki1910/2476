package com.shoecommerce.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import com.shoecommerce.identity.AuthorizationPolicy;
import com.shoecommerce.identity.SessionPrincipal;
import com.shoecommerce.platform.api.InvalidRequestException;

class NotificationInboxServiceTest {
    @Test
    void rejectsExcessivePageNumbersBeforeOffsetCalculation() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        AuthorizationPolicy authorization = mock(AuthorizationPolicy.class);
        NotificationInboxService service = new NotificationInboxService(
                jdbc, authorization, Clock.fixed(Instant.parse("2026-12-29T07:00:00Z"), ZoneOffset.UTC));
        SessionPrincipal actor = mock(SessionPrincipal.class);

        for (int badPage : new int[] { -1, 100_001, Integer.MAX_VALUE }) {
            assertThatThrownBy(() -> service.page(actor, badPage, 50))
                    .isInstanceOfSatisfying(InvalidRequestException.class,
                            error -> assertThat(error.code()).isEqualTo("INVALID_NOTIFICATION_PAGE"));
        }
        verifyNoInteractions(jdbc);
    }
}
