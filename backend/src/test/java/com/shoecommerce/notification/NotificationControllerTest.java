package com.shoecommerce.notification;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.core.MethodParameter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

import com.shoecommerce.identity.AuthorizationPolicy;
import com.shoecommerce.identity.PermissionCode;
import com.shoecommerce.identity.SessionPrincipal;
import com.shoecommerce.platform.api.ApiExceptionHandler;
import com.shoecommerce.platform.api.InvalidRequestException;
import com.shoecommerce.platform.api.ResourceNotFoundException;

class NotificationControllerTest {
    private static final Instant NOW = Instant.parse("2026-12-29T02:00:00Z");

    @Test
    void servesNotificationsWithNoStoreHeaderAndValidatesPageBounds() throws Exception {
        NotificationInboxService inbox = mock(NotificationInboxService.class);
        UUID notificationId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        when(inbox.page(any(), eq(0), eq(20))).thenReturn(new NotificationInboxService.NotificationPage(
                List.of(new NotificationInboxService.OrderNotificationView(
                        notificationId, orderId, "SC-ABCDEF12", "ORDER_CONFIRMED", NOW, null)),
                0, 20, false, 1));
        when(inbox.page(any(), eq(-1), eq(20)))
                .thenThrow(new InvalidRequestException("INVALID_NOTIFICATION_PAGE", "Invalid page"));
        when(inbox.unreadCount(any())).thenReturn(new NotificationInboxService.UnreadCountView(1));
        when(inbox.markRead(any(), eq(notificationId))).thenReturn(new NotificationInboxService.UnreadCountView(0));

        MockMvc mvc = standaloneMvc(inbox);

        mvc.perform(get("/api/v1/notifications"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.unreadCount").value(1))
                .andExpect(jsonPath("$.items[0].id").value(notificationId.toString()))
                .andExpect(jsonPath("$.items[0].orderReference").value("SC-ABCDEF12"));
        mvc.perform(get("/api/v1/notifications").param("page", "-1"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/notifications/unread-count"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.unreadCount").value(1));
        mvc.perform(post("/api/v1/notifications/{id}/read", notificationId))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.unreadCount").value(0));
    }

    @Test
    void returnsNotFoundForForeignOrMissingNotificationAndEnforcesPermission() throws Exception {
        NotificationInboxService inbox = mock(NotificationInboxService.class);
        UUID foreignId = UUID.randomUUID();
        when(inbox.markRead(any(), eq(foreignId)))
                .thenThrow(new ResourceNotFoundException("NOTIFICATION_NOT_FOUND", "Notification not found."));
        when(inbox.unreadCount(any())).thenThrow(new AccessDeniedException("denied"));

        MockMvc mvc = standaloneMvc(inbox);

        mvc.perform(post("/api/v1/notifications/{id}/read", foreignId))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/notifications/unread-count"))
                .andExpect(status().isForbidden());
    }

    @Test
    void inboxServiceQueriesOnlySentOwnedNotificationsAndUsesCoalesceForIdempotentRead() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        AuthorizationPolicy authorization = mock(AuthorizationPolicy.class);
        SessionPrincipal actor = mock(SessionPrincipal.class);
        UUID actorId = UUID.randomUUID();
        UUID notificationId = UUID.randomUUID();
        when(actor.publicId()).thenReturn(actorId);
        when(jdbc.update(any(String.class), any(LocalDateTime.class), eq(notificationId), eq(actorId))).thenReturn(1);
        when(jdbc.queryForObject(any(String.class), eq(Long.class), eq(actorId))).thenReturn(0L);
        when(jdbc.query(any(String.class), org.mockito.ArgumentMatchers.<RowMapper<NotificationInboxService.OrderNotificationView>>any(),
                eq(actorId), eq(0), eq(21))).thenReturn(List.of());

        NotificationInboxService service = new NotificationInboxService(jdbc, authorization, Clock.fixed(NOW, ZoneOffset.UTC));
        service.page(actor, 0, 20);
        service.markRead(actor, notificationId);

        verify(authorization, org.mockito.Mockito.times(2)).requirePermission(actor, PermissionCode.ORDER_PLACE);
        verify(jdbc).update(org.mockito.ArgumentMatchers.contains("COALESCE(read_at, ?)"),
                eq(LocalDateTime.ofInstant(NOW, ZoneOffset.UTC)), eq(notificationId), eq(actorId));
    }

    private static MockMvc standaloneMvc(NotificationInboxService inbox) {
        SessionPrincipal principal = mock(SessionPrincipal.class);
        return MockMvcBuilders.standaloneSetup(new NotificationController(inbox))
                .setControllerAdvice(new ApiExceptionHandler())
                .setCustomArgumentResolvers(new HandlerMethodArgumentResolver() {
                    @Override
                    public boolean supportsParameter(MethodParameter parameter) {
                        return SessionPrincipal.class.isAssignableFrom(parameter.getParameterType());
                    }

                    @Override
                    public Object resolveArgument(MethodParameter parameter, ModelAndViewContainer mavContainer,
                            NativeWebRequest webRequest, WebDataBinderFactory binderFactory) {
                        return principal;
                    }
                })
                .build();
    }
}
