package com.shoecommerce.search;

import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.Locale;
import java.util.Set;

/**
 * Nghiệp vụ Auto-tagging (P3): kiểm tra ảnh upload và gọi AI đề xuất thẻ sản phẩm.
 * Tuyệt đối không ghi vào database; admin phải xem lại/sửa rồi mới bấm lưu.
 */
@Service
public class ProductTaggingService {

    private static final Set<String> ALLOWED_MIME_TYPES = Set.of("image/jpeg", "image/png");

    private final ProductTaggingClient taggingClient;

    public ProductTaggingService(ProductTaggingClient taggingClient) {
        this.taggingClient = taggingClient;
    }

    public ProductTaggingClient.ProductTagSuggestion suggestTags(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("Vui lòng chọn ảnh giày (JPEG hoặc PNG).");
        }
        String contentType = file.getContentType();
        if (contentType == null || !ALLOWED_MIME_TYPES.contains(contentType.toLowerCase(Locale.ROOT))) {
            throw new IllegalArgumentException("Chỉ chấp nhận ảnh định dạng JPEG hoặc PNG.");
        }
        if (file.getSize() > SearchService.MAX_IMAGE_BYTES) {
            throw new IllegalArgumentException("Dung lượng ảnh tối đa là 5 MB.");
        }

        byte[] imageBytes;
        try {
            imageBytes = file.getBytes();
        } catch (IOException ex) {
            throw new IllegalArgumentException("Không thể đọc dữ liệu ảnh upload.", ex);
        }

        return taggingClient.suggestTags(imageBytes, contentType.toLowerCase(Locale.ROOT));
    }
}
