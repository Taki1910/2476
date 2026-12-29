package com.shoecommerce.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;

import com.shoecommerce.notification.InAppNotificationAdapter.DeliveryItem;

class NotificationDeliveryServiceTest {
    private static final Instant NOW = Instant.parse("2026-12-29T02:00:00Z");

    @Test
    void computesBoundedExponentialBackoff() {
        assertThat(NotificationDeliveryService.backoffDelay(1)).isEqualTo(Duration.ofSeconds(30));
        assertThat(NotificationDeliveryService.backoffDelay(2)).isEqualTo(Duration.ofSeconds(60));
        assertThat(NotificationDeliveryService.backoffDelay(3)).isEqualTo(Duration.ofSeconds(120));
        assertThat(NotificationDeliveryService.backoffDelay(4)).isEqualTo(Duration.ofSeconds(240));
        assertThat(NotificationDeliveryService.backoffDelay(5)).isEqualTo(Duration.ofSeconds(480));
        assertThat(NotificationDeliveryService.backoffDelay(10)).isEqualTo(Duration.ofMinutes(15));
    }

    @Test
    void marksFinalFailureTerminalAfterMaxRetries() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        InAppNotificationAdapter adapter = mock(InAppNotificationAdapter.class);
        UUID token = UUID.randomUUID();
        when(jdbc.query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<Integer>>any(), eq(10L), eq(token)))
                .thenReturn(List.of(NotificationDeliveryService.MAX_FAILURES - 1));
        when(jdbc.update(anyString(), eq(NotificationDeliveryService.MAX_FAILURES), eq(10L), eq(token)))
                .thenReturn(1);

        NotificationDeliveryService service = new NotificationDeliveryService(
                jdbc, Clock.fixed(NOW, ZoneOffset.UTC), adapter, new ImmediateTransactions());

        assertThat(service.recordFailure(10L, token)).isTrue();
        verify(jdbc).update(anyString(), eq(NotificationDeliveryService.MAX_FAILURES), eq(10L), eq(token));
    }

    @Test
    void schedulesRetryWaitBeforeMaxRetriesAndRecordsFailureWhenAdapterThrows() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        InAppNotificationAdapter adapter = mock(InAppNotificationAdapter.class);
        UUID id = UUID.randomUUID();
        UUID token = UUID.randomUUID();
        DeliveryItem item = new DeliveryItem(7L, id, token, 0);

        when(jdbc.query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<DeliveryItem>>any(),
                anyInt(), any(LocalDateTime.class), any(LocalDateTime.class), any(UUID.class), any(LocalDateTime.class)))
                .thenReturn(List.of(item));
        when(jdbc.query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<Integer>>any(), eq(7L), eq(token)))
                .thenReturn(List.of(0));
        when(jdbc.update(anyString(), eq(1), any(LocalDateTime.class), eq(7L), eq(token))).thenReturn(1);
        doThrow(new IllegalStateException("adapter unavailable")).when(adapter).deliver(item);

        NotificationDeliveryService service = new NotificationDeliveryService(
                jdbc, Clock.fixed(NOW, ZoneOffset.UTC), adapter, new ImmediateTransactions());

        assertThat(service.processDue()).isZero();
        LocalDateTime expectedRetryAt = LocalDateTime.ofInstant(NOW.plusSeconds(30), ZoneOffset.UTC);
        verify(jdbc).update(anyString(), eq(1), eq(expectedRetryAt), eq(7L), eq(token));
    }

    @Test
    void returnsFalseWhenStaleClaimTokenCannotCompleteOrFail() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        UUID staleToken = UUID.randomUUID();
        when(jdbc.update(anyString(), any(LocalDateTime.class), eq(9L), eq(staleToken))).thenReturn(0);
        when(jdbc.query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<Integer>>any(), eq(9L), eq(staleToken)))
                .thenReturn(List.of());

        NotificationDeliveryService service = new NotificationDeliveryService(
                jdbc, Clock.fixed(NOW, ZoneOffset.UTC), mock(InAppNotificationAdapter.class), new ImmediateTransactions());

        assertThat(service.completeSent(9L, staleToken)).isFalse();
        assertThat(service.recordFailure(9L, staleToken)).isFalse();
    }

    private static final class ImmediateTransactions implements PlatformTransactionManager {
        @Override
        public TransactionStatus getTransaction(TransactionDefinition definition) {
            return new SimpleTransactionStatus();
        }

        @Override
        public void commit(TransactionStatus status) { }

        @Override
        public void rollback(TransactionStatus status) { }
    }
}
