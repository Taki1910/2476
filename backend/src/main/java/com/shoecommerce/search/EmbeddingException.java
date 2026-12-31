package com.shoecommerce.search;

/**
 * Lỗi khi tạo hoặc xử lý vector embedding (thiếu API key, timeout, vượt rate limit 429, phản hồi không hợp lệ).
 */
public class EmbeddingException extends RuntimeException {
    public EmbeddingException(String message) {
        super(message);
    }

    public EmbeddingException(String message, Throwable cause) {
        super(message, cause);
    }
}
