package com.shoecommerce.search;

import java.math.BigDecimal;

/**
 * Chuẩn hóa câu tìm kiếm tự nhiên của khách và bóc tách bộ lọc SQL có cấu trúc.
 * Kết quả chỉ mang tính đề xuất; lỗi hoặc timeout ở AI phải fallback về câu gốc.
 */
public interface QueryRewriteClient {

    RewrittenQuery rewrite(String rawQuery);

    record RewrittenQuery(
            String cleanQuery,
            BigDecimal minPrice,
            BigDecimal maxPrice,
            String color,
            String category) {

        public static RewrittenQuery raw(String query) {
            return new RewrittenQuery(query, null, null, null, null);
        }
    }
}
