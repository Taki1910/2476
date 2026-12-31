package com.shoecommerce.search;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.mock.web.MockMultipartFile;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Unit test cho SearchService với EmbeddingClient giả (không gọi API Gemini thật).
 */
class SearchServiceTest {

    private final EmbeddingClient fakeClient = new EmbeddingClient() {
        @Override
        public List<Double> embedImage(byte[] image, String mimeType) {
            return List.of(1.0, 0.0, 0.0);
        }

        @Override
        public List<Double> embedText(String text) {
            return List.of(0.0, 1.0, 0.0);
        }

        @Override
        public String modelName() {
            return "fake-embedding";
        }
    };

    @Test
    void searchByImage_rejectsInvalidMimeType() {
        ProductEmbeddingRepository repo = mock(ProductEmbeddingRepository.class);
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        SearchService service = new SearchService(fakeClient, repo, jdbc, Clock.systemUTC());

        MockMultipartFile file = new MockMultipartFile(
                "file", "shoe.webp", "image/webp", new byte[]{1, 2, 3});

        assertThatThrownBy(() -> service.searchByImage(file, 8))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("JPEG hoặc PNG");
    }

    @Test
    void searchByImage_rejectsFileLargerThan5Mb() {
        ProductEmbeddingRepository repo = mock(ProductEmbeddingRepository.class);
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        SearchService service = new SearchService(fakeClient, repo, jdbc, Clock.systemUTC());

        byte[] oversized = new byte[(int) SearchService.MAX_IMAGE_BYTES + 1];
        MockMultipartFile file = new MockMultipartFile(
                "file", "big.jpg", "image/jpeg", oversized);

        assertThatThrownBy(() -> service.searchByImage(file, 8))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("5 MB");
    }

    @Test
    @SuppressWarnings("unchecked")
    void searchByImage_returnsOrderedNearestProducts() {
        ProductEmbeddingRepository repo = mock(ProductEmbeddingRepository.class);
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        SearchService service = new SearchService(fakeClient, repo, jdbc, Clock.systemUTC());

        when(repo.findNearest(eq(EmbeddingKind.IMAGE), any(), anyInt(), any(LocalDateTime.class)))
                .thenReturn(List.of(new ProductEmbeddingRepository.SimilarityMatch(10L, 0.12)));
        when(jdbc.query(anyString(), any(RowMapper.class), eq(10L)))
                .thenReturn(List.of());

        MockMultipartFile file = new MockMultipartFile(
                "file", "shoe.jpg", "image/jpeg", new byte[]{1, 2, 3});

        List<SearchService.SearchProductResult> results = service.searchByImage(file, 8);
        assertThat(results).isEmpty();
    }

    @Test
    void searchByText_rejectsBlankAndTooLongQuery() {
        ProductEmbeddingRepository repo = mock(ProductEmbeddingRepository.class);
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        SearchService service = new SearchService(fakeClient, repo, jdbc, Clock.systemUTC());

        assertThatThrownBy(() -> service.searchByText("   ", 8))
                .isInstanceOf(IllegalArgumentException.class);

        String tooLong = "a".repeat(SearchService.MAX_QUERY_LENGTH + 1);
        assertThatThrownBy(() -> service.searchByText(tooLong, 8))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("300");
    }

    @Test
    void searchByImage_propagatesEmbeddingExceptionClearly() {
        EmbeddingClient failingClient = new EmbeddingClient() {
            @Override
            public List<Double> embedImage(byte[] image, String mimeType) {
                throw new EmbeddingException("Gemini HTTP 429");
            }

            @Override
            public List<Double> embedText(String text) {
                throw new EmbeddingException("Gemini HTTP 429");
            }

            @Override
            public String modelName() {
                return "fake";
            }
        };
        ProductEmbeddingRepository repo = mock(ProductEmbeddingRepository.class);
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        SearchService service = new SearchService(failingClient, repo, jdbc, Clock.systemUTC());

        MockMultipartFile file = new MockMultipartFile(
                "file", "shoe.png", "image/png", new byte[]{1, 2, 3});

        assertThatThrownBy(() -> service.searchByImage(file, 8))
                .isInstanceOf(EmbeddingException.class)
                .hasMessageContaining("429");
    }
}
