package com.shoecommerce.fitting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import com.shoecommerce.platform.api.ResourceNotFoundException;

class ShoeFitServiceTest {
    @Test
    void doesNotReadImageBytesWhenProductDoesNotExist() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        FitImageAnalyzer analyzer = mock(FitImageAnalyzer.class);
        FitRecommendationEngine engine = mock(FitRecommendationEngine.class);
        UUID productId = UUID.randomUUID();
        when(jdbc.queryForObject(anyString(), eq(Integer.class), eq(productId))).thenReturn(0);
        AtomicBoolean read = new AtomicBoolean(false);

        ShoeFitService service = new ShoeFitService(jdbc, analyzer, engine);
        assertThatThrownBy(() -> service.analyze(productId, null, () -> {
            read.set(true);
            return new byte[] { 1, 2, 3 };
        })).isInstanceOf(ResourceNotFoundException.class);

        assertThat(read).isFalse();
        verifyNoInteractions(analyzer, engine);
    }

    @Test
    @SuppressWarnings("unchecked")
    void doesNotReadImageBytesWhenProductHasNoFitProfile() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        FitImageAnalyzer analyzer = mock(FitImageAnalyzer.class);
        FitRecommendationEngine engine = mock(FitRecommendationEngine.class);
        UUID productId = UUID.randomUUID();
        when(jdbc.queryForObject(anyString(), eq(Integer.class), eq(productId))).thenReturn(1);
        when(jdbc.query(anyString(), any(RowMapper.class), eq(productId))).thenReturn(List.of());
        AtomicBoolean read = new AtomicBoolean(false);

        ShoeFitService service = new ShoeFitService(jdbc, analyzer, engine);
        ShoeFitService.FitResult result = service.analyze(productId, null, () -> {
            read.set(true);
            return new byte[] { 1, 2, 3 };
        });

        assertThat(result.status()).isEqualTo("UNSUPPORTED_PRODUCT");
        assertThat(read).isFalse();
        verifyNoInteractions(analyzer, engine);
    }

    @Test
    void fitCapacityExceptionIncludesRetryAfterSeconds() {
        assertThat(new ShoeFitService.FitCapacityException().retryAfterSeconds()).isEqualTo(5L);
    }
}
