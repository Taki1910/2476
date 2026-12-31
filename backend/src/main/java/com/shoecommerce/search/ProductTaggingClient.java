package com.shoecommerce.search;

import java.util.List;

/**
 * Giao diện gọi AI phân tích ảnh giày để gợi ý tên, danh mục, kiểu dáng, màu sắc và mô tả (P3).
 * Kết quả chỉ mang tính đề xuất; admin luôn kiểm tra/sửa trước khi lưu vào DB.
 */
public interface ProductTaggingClient {

    ProductTagSuggestion suggestTags(byte[] image, String mimeType);

    record ProductTagSuggestion(
            String suggestedName,
            String suggestedCategory,
            String suggestedStyle,
            List<String> suggestedColors,
            String suggestedDescription) {}
}
