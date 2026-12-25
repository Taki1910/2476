package com.shoecommerce.promotion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import com.shoecommerce.audit.AuditWriter;
import com.shoecommerce.identity.AuthorizationPolicy;

class PromotionOrderAdjustmentsTest {

    @Test
    @SuppressWarnings("unchecked")
    void includesAndAggregatesItemLevelPromotionsWhenNoOrderLevelRowsExist() throws Exception {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        PromotionService service = new PromotionService(jdbc, mock(AuthorizationPolicy.class), mock(AuditWriter.class),
                Clock.fixed(Instant.parse("2026-12-01T10:00:00Z"), ZoneOffset.UTC));

        UUID orderId = UUID.randomUUID();
        UUID familyId = UUID.randomUUID();
        UUID revisionId = UUID.randomUUID();
        UUID variantA = UUID.randomUUID();
        UUID variantB = UUID.randomUUID();
        LocalDateTime appliedAt = LocalDateTime.of(2026, 12, 1, 10, 0);

        when(jdbc.query(argThat((String sql) -> sql != null && sql.contains("commerce_order_item_adjustment")),
                any(RowMapper.class), eq(orderId)))
                .thenAnswer(invocation -> {
                    RowMapper<?> mapper = invocation.getArgument(1);
                    java.sql.ResultSet rs1 = mockResultSet(orderId, familyId, revisionId, 1,
                            "Court Weekend", "ITEM_FIXED", "ITEM", 1_450_000L, null, 100_000L, 100_000L, appliedAt, variantA);
                    java.sql.ResultSet rs2 = mockResultSet(orderId, familyId, revisionId, 1,
                            "Court Weekend", "ITEM_FIXED", "ITEM", 1_450_000L, null, 100_000L, 100_000L, appliedAt, variantB);
                    return List.of(mapper.mapRow(rs1, 0), mapper.mapRow(rs2, 1));
                });

        when(jdbc.query(argThat((String sql) -> sql != null && sql.contains("FROM commerce_order_adjustment")),
                any(RowMapper.class), eq(orderId)))
                .thenReturn(List.of());

        List<PromotionService.OrderAdjustment> single = service.orderAdjustments(orderId);
        assertThat(single).hasSize(1);
        assertThat(single.getFirst().layer()).isEqualTo("ITEM");
        assertThat(single.getFirst().name()).isEqualTo("Court Weekend");
        assertThat(single.getFirst().appliedAmount()).isEqualTo(200_000L);
        assertThat(single.getFirst().qualifyingBaseAmount()).isEqualTo(2_900_000L);
        assertThat(single.getFirst().allocations()).extracting(PromotionService.OrderAllocation::variantId)
                .containsExactly(variantA, variantB);

        Map<UUID, List<PromotionService.OrderAdjustment>> batch = service.orderAdjustmentsByOrders(List.of(orderId));
        assertThat(batch).containsKey(orderId);
        assertThat(batch.get(orderId)).hasSize(1);
        assertThat(batch.get(orderId).getFirst().appliedAmount()).isEqualTo(200_000L);
    }

    private static java.sql.ResultSet mockResultSet(UUID orderId, UUID familyId, UUID revisionId, int revision,
            String name, String effectType, String layer, long base, BigDecimal percentage, Long fixed, long amount,
            LocalDateTime appliedAt, UUID variantId) throws Exception {
        java.sql.ResultSet rs = mock(java.sql.ResultSet.class);
        when(rs.getObject(1, UUID.class)).thenReturn(orderId);
        when(rs.getObject(2, UUID.class)).thenReturn(familyId);
        when(rs.getObject(3, UUID.class)).thenReturn(revisionId);
        when(rs.getInt(4)).thenReturn(revision);
        when(rs.getString(5)).thenReturn(name);
        when(rs.getString(6)).thenReturn(effectType);
        when(rs.getString(7)).thenReturn(layer);
        when(rs.getLong(8)).thenReturn(base);
        when(rs.getBigDecimal(9)).thenReturn(percentage);
        when(rs.getLong(10)).thenReturn(fixed == null ? 0L : fixed);
        when(rs.wasNull()).thenReturn(fixed == null);
        when(rs.getLong(11)).thenReturn(amount);
        when(rs.getObject(12, LocalDateTime.class)).thenReturn(appliedAt);
        when(rs.getObject(13, UUID.class)).thenReturn(variantId);
        return rs;
    }
}
