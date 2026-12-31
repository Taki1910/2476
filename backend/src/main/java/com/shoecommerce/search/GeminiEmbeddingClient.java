package com.shoecommerce.search;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.net.http.HttpClient;
import java.util.Base64;
import java.util.List;
import java.util.Map;

/**
 * Triển khai EmbeddingClient gọi Gemini API (mặc định gemini-embedding-2, output 768 chiều).
 * API key đọc từ cấu hình (biến môi trường GEMINI_API_KEY), không hard-code và không đưa xuống Vue.
 * Hỗ trợ timeout và retry có backoff khi gặp HTTP 429 (rate limit).
 */
@Component
@EnableConfigurationProperties(GeminiEmbeddingProperties.class)
public class GeminiEmbeddingClient implements EmbeddingClient {

    private final GeminiEmbeddingProperties properties;
    private final RestClient restClient;

    public GeminiEmbeddingClient(GeminiEmbeddingProperties properties) {
        this.properties = properties;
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
    public List<Double> embedImage(byte[] image, String mimeType) {
        ensureConfigured();
        // Gửi ảnh dưới dạng base64 inline_data để không cần upload hay lưu ảnh khách trên server
        Map<String, Object> body = Map.of(
                "content", Map.of("parts", List.of(Map.of(
                        "inline_data", Map.of(
                                "mime_type", mimeType,
                                "data", Base64.getEncoder().encodeToString(image))))),
                "output_dimensionality", properties.getDimension());
        return callEmbedContent(body);
    }

    @Override
    public List<Double> embedText(String text) {
        ensureConfigured();
        Map<String, Object> body = Map.of(
                "content", Map.of("parts", List.of(Map.of("text", text))),
                "output_dimensionality", properties.getDimension());
        return callEmbedContent(body);
    }

    @Override
    public String modelName() {
        return properties.getModel();
    }

    private void ensureConfigured() {
        if (!properties.isEnabled()) {
            throw new EmbeddingException("Tính năng AI embedding hiện đang tắt (gemini.embedding.enabled=false).");
        }
        if (properties.getApiKey() == null || properties.getApiKey().isBlank()) {
            throw new EmbeddingException("Chưa cấu hình GEMINI_API_KEY cho tính năng tìm kiếm AI.");
        }
    }

    private List<Double> callEmbedContent(Map<String, Object> body) {
        String uri = "/models/" + properties.getModel() + ":embedContent";
        int maxAttempts = Math.max(1, properties.getMaxRetries() + 1);
        long backoffMs = 400L;

        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                EmbeddingResponse response = restClient.post()
                        .uri(uri)
                        .header("x-goog-api-key", properties.getApiKey())
                        .body(body)
                        .retrieve()
                        .body(EmbeddingResponse.class);

                if (response == null || response.embedding() == null || response.embedding().values() == null) {
                    throw new EmbeddingException("Gemini API trả về dữ liệu embedding rỗng.");
                }
                List<Double> values = response.embedding().values();
                if (values.size() != properties.getDimension()) {
                    throw new EmbeddingException(
                            "Số chiều vector không khớp cấu hình: nhận " + values.size()
                                    + ", kỳ vọng " + properties.getDimension());
                }
                return values;
            } catch (RestClientResponseException ex) {
                // Gặp HTTP 429 (vượt giới hạn lượt gọi) thì retry có backoff giới hạn số lần
                if (ex.getStatusCode().value() == HttpStatus.TOO_MANY_REQUESTS.value() && attempt < maxAttempts) {
                    sleepQuietly(backoffMs);
                    backoffMs *= 2;
                    continue;
                }
                throw new EmbeddingException("Lỗi gọi Gemini Embedding API: HTTP " + ex.getStatusCode().value(), ex);
            } catch (EmbeddingException ex) {
                throw ex;
            } catch (Exception ex) {
                throw new EmbeddingException("Không thể kết nối Gemini Embedding API: " + ex.getMessage(), ex);
            }
        }
        throw new EmbeddingException("Đã vượt quá số lần thử lại khi gọi Gemini Embedding API.");
    }

    private void sleepQuietly(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new EmbeddingException("Bị gián đoạn khi chờ retry Gemini API.", e);
        }
    }

    record EmbeddingResponse(Embedding embedding) {}

    record Embedding(List<Double> values) {}
}
