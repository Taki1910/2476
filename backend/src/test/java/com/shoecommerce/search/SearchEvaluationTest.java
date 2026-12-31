package com.shoecommerce.search;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.io.InputStream;
import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Harness đo Recall@5 và false-positive trên bộ golden-queries.json.
 * Gắn @Tag("eval") để không bắt buộc gọi Gemini API thật khi chạy CI offline.
 */
@Tag("eval")
@SpringBootTest
class SearchEvaluationTest {

    @Autowired
    private SearchService searchService;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void evaluateGoldenQueries() throws Exception {
        List<GoldenQuery> queries;
        try (InputStream is = getClass().getResourceAsStream("/search/golden-queries.json")) {
            assertThat(is).isNotNull();
            queries = objectMapper.readValue(is, new TypeReference<>() {});
        }

        int positiveTotal = 0;
        int hitAt5 = 0;
        int negativeTotal = 0;
        int falsePositive = 0;

        for (GoldenQuery q : queries) {
            ProductEmbeddingRepository.SearchFilter filter = new ProductEmbeddingRepository.SearchFilter(
                    q.minPrice(), q.maxPrice(), q.category(), q.color(), q.inStock());
            List<SearchService.SearchProductResult> results = searchService.searchByText(q.query(), 5, filter);

            if (q.expectEmpty()) {
                negativeTotal++;
                if (!results.isEmpty()) {
                    falsePositive++;
                }
                System.out.printf("[NEG] %s -> count=%d (maxDist=%s)%n",
                        q.id(),
                        results.size(),
                        results.isEmpty() ? "-" : String.format("%.4f", results.getFirst().distance()));
                continue;
            }

            if (q.expectedProductNames() == null || q.expectedProductNames().isEmpty()) {
                System.out.printf("[SKIP] %s -> awaiting approved expectedProductNames (returned %d)%n",
                        q.id(), results.size());
                continue;
            }

            positiveTotal++;
            Set<String> returnedNames = results.stream()
                    .map(SearchService.SearchProductResult::name)
                    .collect(Collectors.toSet());
            boolean matched = q.expectedProductNames().stream().anyMatch(returnedNames::contains);
            if (matched) {
                hitAt5++;
            }
            System.out.printf("[POS] %s -> hit=%s returned=%s%n", q.id(), matched, returnedNames);
        }

        System.out.printf("=== SUMMARY === Hit@5=%d/%d | Negative FP=%d/%d%n",
                hitAt5, positiveTotal, falsePositive, negativeTotal);
    }

    record GoldenQuery(
            String id,
            String query,
            BigDecimal minPrice,
            BigDecimal maxPrice,
            String category,
            String color,
            Boolean inStock,
            List<String> expectedProductNames,
            boolean expectEmpty,
            String note) {}
}
