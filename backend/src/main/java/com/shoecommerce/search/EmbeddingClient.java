package com.shoecommerce.search;

import java.util.List;

/**
 * Giao diện gọi nhà cung cấp AI để chuyển ảnh hoặc văn bản thành vector embedding.
 * Tách interface giúp sau này có thể đổi nhà cung cấp AI mà không sửa phần tìm kiếm.
 */
public interface EmbeddingClient {

    /** Tạo vector embedding cho ảnh giày (JPEG/PNG). */
    List<Double> embedImage(byte[] image, String mimeType);

    /** Tạo vector embedding cho câu mô tả nhu cầu tìm kiếm hoặc thông tin sản phẩm. */
    List<Double> embedText(String text);

    /** Tên model hiện đang sử dụng (lưu kèm DB để biết khi nào cần tạo lại vector). */
    String modelName();
}
