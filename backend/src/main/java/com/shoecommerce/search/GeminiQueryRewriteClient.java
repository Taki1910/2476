package com.shoecommerce.search;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * Triển khai QueryRewriteClient bằng Gemini Flash structured JSON output.
 * Dùng cờ riêng gemini.query-rewrite.enabled (mặc định false), timeout tối đa 5 giây;
 * nếu tắt hoặc lỗi sẽ fallback về câu gốc.
 */
@Component
@EnableConfigurationProperties(GeminiQueryRewriteProperties.class)
public class GeminiQueryRewriteClient implements QueryRewriteClient {

    private static final Logger log = LoggerFactory.getLogger(GeminiQueryRewriteClient.class);

    private static final String REWRITE_PROMPT =
            "Bạn là bộ chuẩn hóa truy vấn tìm kiếm giày tiếng Việt. "
                    + "Từ câu tìm kiếm của khách, hãy: "
                    + "1) Viết lại cleanQuery ngắn gọn, sạch chính tả, giữ ý định sử dụng/kiểu dáng/cảm giác mang, bỏ các cụm lọc giá nếu đã tách. "
                    + "2) Bóc tách bộ lọc nếu có: minPrice (VND, số nguyên hoặc null), maxPrice (VND, số nguyên hoặc null; ví dụ '1 củ'/'1tr'/'1 triệu' = 1000000), "
                    + "color (màu sắc tiếng Việt ngắn gọn hoặc null), category (Running, Everyday, Trail, Court, Slip-on hoặc null). "
                    + "Không bịa thêm thông tin không có trong câu tìm kiếm.";

    private static final Map<String, Object> RESPONSE_SCHEMA = Map.of(
            "type", "OBJECT",
            "properties", Map.of(
                    "cleanQuery", Map.of("type", "STRING"),
                    "minPrice", Map.of("type", "NUMBER", "nullable", true),
                    "maxPrice", Map.of("type", "NUMBER", "nullable", true),
                    "color", Map.of("type", "STRING", "nullable", true),
                    "category", Map.of("type", "STRING", "nullable", true)),
            "required", List.of("cleanQuery"));

    private final GeminiQueryRewriteProperties properties;
    private final ObjectMapper objectMapper;
    private final RestClient restClient;

    public GeminiQueryRewriteClient(GeminiQueryRewriteProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        Duration effectiveTimeout = properties.getTimeout();
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(effectiveTimeout)
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(effectiveTimeout);
        this.restClient = RestClient.builder()
                .baseUrl(properties.getBaseUrl())
                .requestFactory(requestFactory)
                .build();
    }

    @Override
    public RewrittenQuery rewrite(String rawQuery) {
        if (!properties.isEnabled() || properties.getApiKey() == null || properties.getApiKey().isBlank()) {
            return RewrittenQuery.raw(rawQuery);
        }
        try {
            Map<String, Object> body = Map.of(
                    "contents", List.of(Map.of(
                            "parts", List.of(Map.of("text", REWRITE_PROMPT + "\n\nCâu tìm kiếm: " + rawQuery)))),
                    "generationConfig", Map.of(
                            "responseMimeType", "application/json",
                            "thinkingConfig", Map.of("thinkingLevel", "low"),
                            "responseSchema", RESPONSE_SCHEMA));

            String uri = "/models/" + properties.getModel() + ":generateContent";
            GeminiProductTaggingClient.GenerateContentResponse response = restClient.post()
                    .uri(uri)
                    .header("x-goog-api-key", properties.getApiKey())
                    .body(body)
                    .retrieve()
                    .body(GeminiProductTaggingClient.GenerateContentResponse.class);

            String text = extractFirstText(response);
            if (text == null || text.isBlank()) {
                return RewrittenQuery.raw(rawQuery);
            }
            RewrittenQuery parsed = objectMapper.readValue(text, RewrittenQuery.class);
            if (parsed == null || parsed.cleanQuery() == null || parsed.cleanQuery().isBlank()) {
                return RewrittenQuery.raw(rawQuery);
            }
            return new RewrittenQuery(
                    parsed.cleanQuery().trim(),
                    parsed.minPrice(),
                    parsed.maxPrice(),
                    normalizeBlank(parsed.color()),
                    normalizeBlank(parsed.category()));
        } catch (RuntimeException ex) {
            log.warn("Query rewrite failed, falling back to raw query: {}", ex.getMessage());
            return RewrittenQuery.raw(rawQuery);
        }
    }

    private String extractFirstText(GeminiProductTaggingClient.GenerateContentResponse response) {
        if (response == null || response.candidates() == null || response.candidates().isEmpty()) {
            return null;
        }
        GeminiProductTaggingClient.Candidate first = response.candidates().getFirst();
        if (first == null || first.content() == null || first.content().parts() == null || first.content().parts().isEmpty()) {
            return null;
        }
        return first.content().parts().getFirst().text();
    }

    private String normalizeBlank(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }
}
