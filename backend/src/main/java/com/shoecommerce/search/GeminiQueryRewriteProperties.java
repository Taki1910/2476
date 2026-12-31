package com.shoecommerce.search;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Cấu hình gọi Gemini Flash để chuẩn hóa truy vấn tìm kiếm (Query Rewriting).
 * Mặc định tắt (enabled=false) và giới hạn timeout tối đa 5 giây để không chặn luồng search.
 */
@ConfigurationProperties(prefix = "gemini.query-rewrite")
public class GeminiQueryRewriteProperties {

    public static final Duration MAX_TIMEOUT = Duration.ofSeconds(5);

    private boolean enabled = false;
    private String apiKey = "";
    private String baseUrl = "https://generativelanguage.googleapis.com/v1beta";
    private String model = "gemini-3.8-flash";
    private Duration timeout = MAX_TIMEOUT;

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }

    public String getApiKey() { return apiKey; }
    public void setApiKey(String apiKey) { this.apiKey = apiKey; }

    public String getBaseUrl() { return baseUrl; }
    public void setBaseUrl(String baseUrl) { this.baseUrl = baseUrl; }

    public String getModel() { return model; }
    public void setModel(String model) { this.model = model; }

    public Duration getTimeout() {
        if (timeout == null || timeout.isNegative() || timeout.isZero()) {
            return MAX_TIMEOUT;
        }
        return timeout.compareTo(MAX_TIMEOUT) > 0 ? MAX_TIMEOUT : timeout;
    }

    public void setTimeout(Duration timeout) {
        this.timeout = timeout;
    }
}
