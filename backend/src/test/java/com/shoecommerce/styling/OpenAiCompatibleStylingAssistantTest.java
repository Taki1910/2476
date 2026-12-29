package com.shoecommerce.styling;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.shoecommerce.catalog.ProductEvidence;
import com.shoecommerce.styling.StylingAssistant.CatalogCandidate;
import com.shoecommerce.styling.StylingAssistant.CompatibilityLevel;
import com.shoecommerce.styling.StylingAssistant.StylingPrompt;
import com.shoecommerce.styling.StylingAssistant.StylingProviderException;
import com.shoecommerce.styling.StylingAssistant.UnavailableCategory;
import com.sun.net.httpserver.HttpServer;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

class OpenAiCompatibleStylingAssistantTest {
    private final ObjectMapper json = JsonMapper.builder().build();
    private HttpServer server;

    @AfterEach
    void stopServer() {
        if (server != null) server.stop(0);
    }

    @Test
    void failsClosedWhenDisabledOrUnconfigured() {
        StylingPrompt prompt = samplePrompt(UUID.randomUUID());
        assertThat(new OpenAiCompatibleStylingAssistant(false, "key", "deepseek-flash",
                URI.create("https://api.deepseek.com"), Duration.ofSeconds(1), false, json, HttpClient.newHttpClient()).isAvailable())
                .isFalse();
        assertThatThrownBy(() -> new OpenAiCompatibleStylingAssistant(false, "key", "deepseek-flash",
                URI.create("https://api.deepseek.com"), Duration.ofSeconds(1), false, json, HttpClient.newHttpClient()).evaluateOutfit(prompt))
                .isInstanceOf(StylingProviderException.class)
                .extracting(ex -> ((StylingProviderException) ex).category())
                .isEqualTo(UnavailableCategory.DISABLED);
        assertThatThrownBy(() -> new OpenAiCompatibleStylingAssistant(true, " ", "deepseek-flash",
                URI.create("https://api.deepseek.com"), Duration.ofSeconds(1), false, json, HttpClient.newHttpClient()).evaluateOutfit(prompt))
                .isInstanceOf(StylingProviderException.class)
                .extracting(ex -> ((StylingProviderException) ex).category())
                .isEqualTo(UnavailableCategory.NOT_CONFIGURED);
    }

    @ParameterizedTest
    @CsvSource({"'', false", "'/', true", "'/v1', false", "'/v1/', true"})
    void sendsChatCompletionsVisionPayloadAndParsesStrictAdvice(String basePath, boolean disableThinking) throws Exception {
        UUID candidateId = UUID.fromString("11111111-1111-4111-8111-111111111111");
        AtomicReference<String> capturedBody = new AtomicReference<>();
        AtomicReference<String> capturedPath = new AtomicReference<>();
        AtomicReference<String> capturedAuth = new AtomicReference<>();
        server = HttpServer.create(new InetSocketAddress(0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            capturedPath.set(exchange.getRequestURI().getPath());
            capturedAuth.set(exchange.getRequestHeaders().getFirst("Authorization"));
            capturedBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            String payload = json.writeValueAsString(java.util.Map.of(
                    "choices", List.of(java.util.Map.of(
                            "message", java.util.Map.of(
                                    "content", """
                                            ```json
                                            {"outfitObserved":"Quần kaki be ống suông và áo thun trắng",
                                             "compatibilityLevel":"HIGH",
                                             "reasons":["Màu trắng ngà cân bằng rất tốt với tông kaki be.","Cổ cao hợp với ống quần suông gọn gàng."],
                                             "stylingAdvice":"Kết hợp tất cổ trung trắng ngà hoặc kem để liền mạch tổng thể.",
                                             "suggestedAlternativeIds":["11111111-1111-4111-8111-111111111111","not-a-uuid"]}
                                            ```
                                            """)))));
            byte[] bytes = payload.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();

        var assistant = new OpenAiCompatibleStylingAssistant(true, "secret-key", "deepseek-flash",
                URI.create("http://127.0.0.1:" + server.getAddress().getPort() + basePath), Duration.ofSeconds(3), disableThinking,
                json, HttpClient.newHttpClient());
        var result = assistant.evaluateOutfit(samplePrompt(candidateId));

        assertThat(capturedPath.get()).isEqualTo("/v1/chat/completions");
        assertThat(capturedAuth.get()).isEqualTo("Bearer secret-key");
        assertThat(result.compatibilityLevel()).isEqualTo(CompatibilityLevel.HIGH);
        assertThat(result.outfitObserved()).contains("Quần kaki be");
        assertThat(result.reasons()).hasSize(2);
        assertThat(result.suggestedAlternativeIds()).containsExactly(candidateId);

        JsonNode sent = json.readTree(capturedBody.get());
        assertThat(sent.path("model").asString()).isEqualTo("deepseek-flash");
        assertThat(sent.path("store").asBoolean()).isFalse();
        assertThat(sent.path("thinking").path("type").asString()).isEqualTo(disableThinking ? "disabled" : "");
        assertThat(sent.path("messages").path(1).path("content").path(1).path("image_url").path("url").asString())
                .startsWith("data:image/jpeg;base64,");
    }

    private static StylingPrompt samplePrompt(UUID candidateId) {
        return new StylingPrompt(
                "Court High",
                "Court",
                "Court Originals",
                new ProductEvidence(
                        ProductEvidence.IntendedUse.CASUAL_DAILY,
                        ProductEvidence.PrimarySurface.SMOOTH_HARD_SURFACE,
                        ProductEvidence.UpperConstruction.SYNTHETIC_LEATHER,
                        ProductEvidence.CutProfile.HIGH_TOP,
                        ProductEvidence.PrimarySoleProfile.CUPSOLE),
                "vi",
                new byte[] { (byte) 0xFF, (byte) 0xD8, (byte) 0xFF },
                List.of(new CatalogCandidate(candidateId, "Court Classic", "Court")));
    }
}
