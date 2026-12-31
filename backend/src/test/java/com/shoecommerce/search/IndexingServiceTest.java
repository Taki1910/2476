package com.shoecommerce.search;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.RowMapper;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit test cho IndexingService: kiểm tra bỏ qua khi hash không đổi và tiếp tục batch khi 1 sản phẩm lỗi.
 */
class IndexingServiceTest {

    @Test
    @SuppressWarnings("unchecked")
    void reindexAll_skipsUnchangedHashAndIndexesChangedProducts() {
        AtomicInteger embedCalls = new AtomicInteger();
        EmbeddingClient fakeClient = new EmbeddingClient() {
            @Override
            public List<Double> embedImage(byte[] image, String mimeType) {
                return List.of(1.0, 0.0, 0.0);
            }

            @Override
            public List<Double> embedText(String text) {
                embedCalls.incrementAndGet();
                return List.of(0.0, 1.0, 0.0);
            }

            @Override
            public String modelName() {
                return "gemini-embedding-2";
            }
        };

        ProductEmbeddingRepository repo = mock(ProductEmbeddingRepository.class);
        JdbcTemplate jdbc = mock(JdbcTemplate.class);

        IndexingService.ProductIndexRow unchanged = new IndexingService.ProductIndexRow(
                1L, "Alpha Run", "RUNNING", null, null, null, null, null, null, null, null, null);
        IndexingService.ProductIndexRow changed = new IndexingService.ProductIndexRow(
                2L, "Metro Walk", "EVERYDAY", null, null, null, null, null, null, null, null, null);

        String unchangedHash = IndexingService.sha256(
                IndexingService.buildProductText(unchanged, Set.of()).getBytes(StandardCharsets.UTF_8));

        when(jdbc.query(anyString(), any(RowMapper.class))).thenReturn(List.of(unchanged, changed));
        doNothing().when(jdbc).query(anyString(), any(RowCallbackHandler.class));
        when(repo.findContentHash(1L, EmbeddingKind.TEXT, "gemini-embedding-2"))
                .thenReturn(Optional.of(unchangedHash));
        when(repo.findContentHash(2L, EmbeddingKind.TEXT, "gemini-embedding-2"))
                .thenReturn(Optional.empty());

        IndexingService service = new IndexingService(fakeClient, repo, jdbc);
        IndexingService.ReindexSummary summary = service.reindexAll();

        assertThat(summary.indexedText()).isEqualTo(1);
        assertThat(summary.indexedImage()).isEqualTo(0);
        assertThat(summary.skipped()).isEqualTo(1);
        assertThat(summary.failed()).isEqualTo(0);
        assertThat(summary.imageWarnings()).hasSize(2);
        assertThat(summary.imageWarnings().getFirst()).contains("thiếu primary_image");
        assertThat(embedCalls.get()).isEqualTo(1);
        verify(repo, never()).upsert(eq(1L), eq(EmbeddingKind.TEXT), any(), anyString(), anyString());
        verify(repo).upsert(eq(2L), eq(EmbeddingKind.TEXT), any(), eq("gemini-embedding-2"), anyString());
    }

    @Test
    @SuppressWarnings("unchecked")
    void reindexAll_continuesWhenOneProductFails() {
        EmbeddingClient flakyClient = new EmbeddingClient() {
            int calls = 0;

            @Override
            public List<Double> embedImage(byte[] image, String mimeType) {
                throw new EmbeddingException("not used");
            }

            @Override
            public List<Double> embedText(String text) {
                calls++;
                if (calls == 1) {
                    throw new EmbeddingException("Gemini HTTP 429");
                }
                return List.of(0.1, 0.2, 0.3);
            }

            @Override
            public String modelName() {
                return "gemini-embedding-2";
            }
        };

        ProductEmbeddingRepository repo = mock(ProductEmbeddingRepository.class);
        JdbcTemplate jdbc = mock(JdbcTemplate.class);

        when(jdbc.query(anyString(), any(RowMapper.class))).thenReturn(List.of(
                new IndexingService.ProductIndexRow(
                        10L, "Shoe A", "RUNNING", null, null, null, null, null, null, null, null, null),
                new IndexingService.ProductIndexRow(
                        11L, "Shoe B", "COURT", null, null, null, null, null, null, null, null, null)));
        doNothing().when(jdbc).query(anyString(), any(RowCallbackHandler.class));
        when(repo.findContentHash(any(Long.class), eq(EmbeddingKind.TEXT), anyString()))
                .thenReturn(Optional.empty());

        IndexingService service = new IndexingService(flakyClient, repo, jdbc);
        IndexingService.ReindexSummary summary = service.reindexAll();

        assertThat(summary.failed()).isEqualTo(1);
        assertThat(summary.indexedText()).isEqualTo(1);
        assertThat(summary.skipped()).isEqualTo(0);
        assertThat(summary.imageWarnings()).hasSize(2);
        verify(repo).upsert(eq(11L), eq(EmbeddingKind.TEXT), any(), eq("gemini-embedding-2"), anyString());
    }

    @Test
    void buildProductText_includesVietnameseMaterialCutSoleFitAndIntendedUse() {
        IndexingService.ProductIndexRow row = new IndexingService.ProductIndexRow(
                2L, "Metro Runner", "Running", "Metro Motion", "/products/metro-runner-1200.jpg",
                "MESH_TEXTILE", "LOW_TOP", "FLEX_GROOVED",
                "TRUE_TO_SIZE", "WIDE",
                "ROAD_RUNNING", "ROAD_TRACK");

        String text = IndexingService.buildProductText(row, Set.of("Silver / Ink"));

        assertThat(text)
                .contains("Sản phẩm: Metro Runner")
                .contains("Màu sắc: Silver / Ink")
                .contains("Chất liệu: vải lưới thoáng khí")
                .contains("Cổ giày: cổ thấp")
                .contains("Loại đế: đế rãnh dẻo linh hoạt")
                .contains("Phom giày: chuẩn size, bề ngang rộng cho chân bè")
                .contains("Dịp sử dụng: chạy bộ đường nhựa")
                .contains("Mặt đường phù hợp: đường nhựa, sân chạy");
    }
}
