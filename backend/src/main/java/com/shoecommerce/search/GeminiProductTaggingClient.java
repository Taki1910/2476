package com.shoecommerce.search;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.ObjectMapper;

import java.net.http.HttpClient;
import java.util.Base64;
import java.util.List;
import java.util.Map;

/**
 * Triển khai ProductTaggingClient gọi model Gemini Flash với structured JSON output.
 * API key đọc từ cấu hình server, không hard-code và không đưa xuống Vue.
 */
@Component
@EnableConfigurationProperties(GeminiTaggingProperties.class)
public class GeminiProductTaggingClient implements ProductTaggingClient {

    private static final String TAGGING_PROMPT = """
            Bạn là trợ lý quản lý danh mục cửa hàng giày. Hãy quan sát ảnh đôi giày và đề xuất metadata ngắn gọn, trung thực bằng tiếng Việt:
            - suggestedName: tên gợi ý ngắn gọn cho mẫu giày (tối đa 80 ký tự).
            - suggestedCategory: một nhóm danh mục ngắn (ví dụ: Running, Everyday, Trail, Court, Slip-on).
            - suggestedStyle: kiểu dáng nổi bật (ví dụ: cổ thấp, thể thao tối giản, đế chunky).
            - suggestedColors: danh sách tối đa 3 màu chính nhìn thấy rõ.
            - suggestedDescription: mô tả ngắn 1-2 câu bằng tiếng Việt, không bịa chất liệu hay công nghệ không thấy trong ảnh.
            Chỉ trả về JSON theo đúng schema.
            """;

    private static final Map<String, Object> RESPONSE_SCHEMA = Map.of(
            "type", "OBJECT",
            "properties", Map.of(
                    "suggestedName", Map.of("type", "STRING"),
                    "suggestedCategory", Map.of("type", "STRING"),
                    "suggestedStyle", Map.of("type", "STRING"),
                    "suggestedColors", Map.of(
                            "type", "ARRAY",
                            "items", Map.of("type", "STRING")),
                    "suggestedDescription", Map.of("type", "STRING")),
            "required", List.of(
                    "suggestedName",
                    "suggestedCategory",
                    "suggestedStyle",
                    "suggestedColors",
                    "suggestedDescription"));

    private final GeminiTaggingProperties properties;
    private final ObjectMapper objectMapper;
    private final RestClient restClient;

    public GeminiProductTaggingClient(GeminiTaggingProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(properties.getTimeout())
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(properties.getTimeout());
        this.restClient = RestClient.builder()
                .baseUrl(properties.getBaseUrl())
                .requestFactory(requestFactory)
                .build();
    }

    @Override
    public ProductTagSuggestion suggestTags(byte[] image, String mimeType) {
        ensureConfigured();
        Map<String, Object> body = Map.of(
                "contents", List.of(Map.of(
                        "parts", List.of(
                                Map.of("text", TAGGING_PROMPT),
                                Map.of("inline_data", Map.of(
                                        "mime_type", mimeType,
                                        "data", Base64.getEncoder().encodeToString(image)))))),
                "generationConfig", Map.of(
                        "responseMimeType", "application/json",
                        "responseSchema", RESPONSE_SCHEMA));

        String rawJson = callGenerateContent(body);
        try {
            ProductTagSuggestion suggestion = objectMapper.readValue(rawJson, ProductTagSuggestion.class);
            if (suggestion == null) {
                throw new EmbeddingException("AI gợi ý thẻ trả về dữ liệu rỗng.");
            }
            return new ProductTagSuggestion(
                    safeTrim(suggestion.suggestedName()),
                    safeTrim(suggestion.suggestedCategory()),
                    safeTrim(suggestion.suggestedStyle()),
                    suggestion.suggestedColors() == null ? List.of() : suggestion.suggestedColors(),
                    safeTrim(suggestion.suggestedDescription()));
        } catch (EmbeddingException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new EmbeddingException("Không thể đọc JSON gợi ý thẻ từ Gemini API.", ex);
        }
    }

    private void ensureConfigured() {
        if (!properties.isEnabled()) {
            throw new EmbeddingException("Tính năng AI gợi ý thẻ hiện đang tắt (gemini.tagging.enabled=false).");
        }
        if (properties.getApiKey() == null || properties.getApiKey().isBlank()) {
            throw new EmbeddingException("Chưa cấu hình GEMINI_API_KEY cho tính năng AI gợi ý thẻ.");
        }
    }

    private String callGenerateContent(Map<String, Object> body) {
        String uri = "/models/" + properties.getModel() + ":generateContent";
        int maxAttempts = Math.max(1, properties.getMaxRetries() + 1);
        long backoffMs = 400L;

        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                GenerateContentResponse response = restClient.post()
                        .uri(uri)
                        .header("x-goog-api-key", properties.getApiKey())
                        .body(body)
                        .retrieve()
                        .body(GenerateContentResponse.class);

                String text = extractFirstText(response);
                if (text == null || text.isBlank()) {
                    throw new EmbeddingException("Gemini API không trả về nội dung gợi ý thẻ.");
                }
                return text;
            } catch (RestClientResponseException ex) {
                // Gặp HTTP 429 thì retry có exponential backoff giới hạn số lần
                if (ex.getStatusCode().value() == HttpStatus.TOO_MANY_REQUESTS.value() && attempt < maxAttempts) {
                    sleepQuietly(backoffMs);
                    backoffMs *= 2;
                    continue;
                }
                throw new EmbeddingException("Lỗi gọi Gemini Tagging API: HTTP " + ex.getStatusCode().value(), ex);
            } catch (EmbeddingException ex) {
                throw ex;
            } catch (Exception ex) {
                throw new EmbeddingException("Không thể kết nối Gemini Tagging API: " + ex.getMessage(), ex);
            }
        }
        throw new EmbeddingException("Đã vượt quá số lần thử lại khi gọi Gemini Tagging API.");
    }

    private String extractFirstText(GenerateContentResponse response) {
        if (response == null || response.candidates() == null || response.candidates().isEmpty()) {
            return null;
        }
        Candidate first = response.candidates().getFirst();
        if (first == null || first.content() == null || first.content().parts() == null || first.content().parts().isEmpty()) {
            return null;
        }
        return first.content().parts().getFirst().text();
    }

    private String safeTrim(String value) {
        return value == null ? "" : value.trim();
    }

    private void sleepQuietly(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new EmbeddingException("Bị gián đoạn khi chờ retry Gemini Tagging API.", ex);
        }
    }

    record GenerateContentResponse(List<Candidate> candidates) {}

    record Candidate(Content content) {}

    record Content(List<Part> parts) {}

    record Part(String text) {}
}
