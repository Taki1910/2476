package com.shoecommerce.search;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit test cho ProductTaggingService (P3) dùng ProductTaggingClient giả.
 */
class ProductTaggingServiceTest {

    private final ProductTaggingClient fakeClient = (image, mimeType) ->
            new ProductTaggingClient.ProductTagSuggestion(
                    "Giày chạy bộ tối giản",
                    "Running",
                    "Cổ thấp thể thao",
                    List.of("Trắng", "Xám"),
                    "Thiết kế gọn nhẹ phù hợp chạy bộ và đi hằng ngày.");

    @Test
    void suggestTags_rejectsEmptyFile() {
        ProductTaggingService service = new ProductTaggingService(fakeClient);
        MockMultipartFile empty = new MockMultipartFile("file", "empty.jpg", "image/jpeg", new byte[0]);

        assertThatThrownBy(() -> service.suggestTags(empty))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("chọn ảnh");
    }

    @Test
    void suggestTags_rejectsInvalidMimeType() {
        ProductTaggingService service = new ProductTaggingService(fakeClient);
        MockMultipartFile webp = new MockMultipartFile("file", "shoe.webp", "image/webp", new byte[]{1, 2, 3});

        assertThatThrownBy(() -> service.suggestTags(webp))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("JPEG hoặc PNG");
    }

    @Test
    void suggestTags_rejectsOversizedImage() {
        ProductTaggingService service = new ProductTaggingService(fakeClient);
        byte[] big = new byte[(int) SearchService.MAX_IMAGE_BYTES + 1];
        MockMultipartFile file = new MockMultipartFile("file", "big.png", "image/png", big);

        assertThatThrownBy(() -> service.suggestTags(file))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("5 MB");
    }

    @Test
    void suggestTags_returnsSuggestionWithoutPersisting() {
        ProductTaggingService service = new ProductTaggingService(fakeClient);
        MockMultipartFile file = new MockMultipartFile("file", "shoe.jpg", "image/jpeg", new byte[]{1, 2, 3});

        ProductTaggingClient.ProductTagSuggestion result = service.suggestTags(file);
        assertThat(result.suggestedName()).isEqualTo("Giày chạy bộ tối giản");
        assertThat(result.suggestedCategory()).isEqualTo("Running");
        assertThat(result.suggestedColors()).containsExactly("Trắng", "Xám");
    }

    @Test
    void suggestTags_propagatesAiFailureClearly() {
        ProductTaggingClient failingClient = (image, mimeType) -> {
            throw new EmbeddingException("Gemini Tagging HTTP 429");
        };
        ProductTaggingService service = new ProductTaggingService(failingClient);
        MockMultipartFile file = new MockMultipartFile("file", "shoe.png", "image/png", new byte[]{1, 2, 3});

        assertThatThrownBy(() -> service.suggestTags(file))
                .isInstanceOf(EmbeddingException.class)
                .hasMessageContaining("429");
    }
}
