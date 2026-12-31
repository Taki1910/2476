package com.shoecommerce.search;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Lưu và truy vấn vector embedding bằng JdbcTemplate trên SQL Server 2025.
 * Truyền vector dạng JSON array (ví dụ: [0.1, 0.2, ...]) rồi CAST sang VECTOR(768).
 */
@Repository
public class ProductEmbeddingRepository {

    private final JdbcTemplate jdbcTemplate;

    public ProductEmbeddingRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * Lưu mới hoặc cập nhật vector embedding cho sản phẩm theo loại (IMAGE hoặc TEXT).
     */
    public void upsert(long productId, EmbeddingKind kind, List<Double> vector, String model, String contentHash) {
        String sql = """
                MERGE dbo.product_embedding AS target
                USING (SELECT ? AS product_id, ? AS kind) AS src
                   ON target.product_id = src.product_id AND target.kind = src.kind
                WHEN MATCHED THEN
                    UPDATE SET
                        embedding = CAST(CAST(? AS NVARCHAR(MAX)) AS VECTOR(768)),
                        model = ?,
                        content_hash = ?,
                        updated_at = SYSUTCDATETIME()
                WHEN NOT MATCHED THEN
                    INSERT (product_id, kind, embedding, model, content_hash)
                    VALUES (?, ?, CAST(CAST(? AS NVARCHAR(MAX)) AS VECTOR(768)), ?, ?);
                """;
        String vectorJson = vector.toString();
        String kindName = kind.name();
        jdbcTemplate.update(
                sql,
                productId, kindName,
                vectorJson, model, contentHash,
                productId, kindName, vectorJson, model, contentHash);
    }

    /**
     * Lấy content_hash hiện tại để tránh gọi lại API khi dữ liệu sản phẩm và model không thay đổi.
     */
    public Optional<String> findContentHash(long productId, EmbeddingKind kind, String model) {
        String sql = """
                SELECT content_hash
                FROM dbo.product_embedding
                WHERE product_id = ? AND kind = ? AND model = ?
                """;
        List<String> rows = jdbcTemplate.queryForList(sql, String.class, productId, kind.name(), model);
        return rows.stream().findFirst();
    }

    /**
     * Tìm tối đa `limit` sản phẩm đang bán (có biến thể PUBLISHED và giá còn hiệu lực tại thời điểm `at`)
     * gần nhất theo khoảng cách cosine (càng nhỏ càng giống).
     */
    public List<SimilarityMatch> findNearest(EmbeddingKind kind, List<Double> queryVector, int limit, LocalDateTime at) {
        return findNearest(kind, queryVector, limit, at, SearchFilter.empty(), null);
    }

    /**
     * Hybrid search: kết hợp lọc SQL tất định (giá, danh mục, màu sắc, tồn kho khả dụng)
     * với khoảng cách cosine và ngưỡng `maxDistance` tùy chọn để loại bỏ kết quả nhiễu.
     */
    public List<SimilarityMatch> findNearest(
            EmbeddingKind kind,
            List<Double> queryVector,
            int limit,
            LocalDateTime at,
            SearchFilter filter,
            Double maxDistance) {
        int safeLimit = Math.max(1, Math.min(limit, 50));
        SearchFilter effectiveFilter = filter == null ? SearchFilter.empty() : filter;
        String vectorJson = queryVector.toString();

        List<Object> params = new ArrayList<>();
        StringBuilder sql = new StringBuilder();
        sql.append("""
                SELECT TOP (?)
                    pe.product_id,
                    VECTOR_DISTANCE('cosine', pe.embedding, CAST(CAST(? AS NVARCHAR(MAX)) AS VECTOR(768))) AS distance
                FROM dbo.product_embedding pe
                JOIN dbo.catalog_product cp ON cp.id = pe.product_id
                WHERE pe.kind = ?
                """);
        params.add(safeLimit);
        params.add(vectorJson);
        params.add(kind.name());

        if (maxDistance != null) {
            sql.append("  AND VECTOR_DISTANCE('cosine', pe.embedding, CAST(CAST(? AS NVARCHAR(MAX)) AS VECTOR(768))) <= ?\n");
            params.add(vectorJson);
            params.add(maxDistance);
        }

        if (effectiveFilter.hasCategory()) {
            sql.append("  AND LOWER(cp.category) = LOWER(?)\n");
            params.add(effectiveFilter.category().trim());
        }

        sql.append("""
                  AND EXISTS (
                      SELECT 1
                      FROM dbo.catalog_product_variant v
                      JOIN dbo.pricing_variant_price p ON p.variant_id = v.id
                      OUTER APPLY (
                          SELECT TOP 1
                              CASE
                                  WHEN pr.effect_type = 'ITEM_PERCENT' THEN
                                      CASE
                                          WHEN ROUND(p.amount * (1 - pr.percentage_value / 100.0), 0) < 0 THEN 0
                                          ELSE ROUND(p.amount * (1 - pr.percentage_value / 100.0), 0)
                                      END
                                  WHEN pr.effect_type = 'ITEM_FIXED' THEN
                                      CASE
                                          WHEN p.amount - pr.fixed_amount < 0 THEN 0
                                          ELSE p.amount - pr.fixed_amount
                                      END
                                  ELSE p.amount
                              END AS effective_amount
                          FROM dbo.promotion_product_scope pps
                          JOIN dbo.promotion pr ON pr.id = pps.promotion_id
                          WHERE pps.product_public_id = cp.public_id
                            AND pr.status = 'PUBLISHED'
                            AND pr.layer = 'ITEM'
                            AND pr.effect_type IN ('ITEM_PERCENT', 'ITEM_FIXED')
                            AND pr.valid_from <= ?
                            AND (pr.valid_to IS NULL OR pr.valid_to > ?)
                          ORDER BY pr.priority DESC, pr.public_id ASC
                      ) promo
                      WHERE v.product_id = pe.product_id
                        AND v.lifecycle_status = 'PUBLISHED'
                        AND p.valid_from <= ?
                        AND (p.valid_to IS NULL OR p.valid_to > ?)
                """);
        params.add(at);
        params.add(at);
        params.add(at);
        params.add(at);

        if (effectiveFilter.minPrice() != null) {
            sql.append("        AND COALESCE(promo.effective_amount, p.amount) >= ?\n");
            params.add(effectiveFilter.minPrice());
        }
        if (effectiveFilter.maxPrice() != null) {
            sql.append("        AND COALESCE(promo.effective_amount, p.amount) <= ?\n");
            params.add(effectiveFilter.maxPrice());
        }
        if (effectiveFilter.hasColor()) {
            sql.append("        AND LOWER(v.color) LIKE LOWER(?)\n");
            params.add("%" + effectiveFilter.color().trim() + "%");
        }
        if (Boolean.TRUE.equals(effectiveFilter.inStock())) {
            sql.append("""
                            AND EXISTS (
                                SELECT 1
                                FROM dbo.inventory_balance ib
                                WHERE ib.variant_id = v.id
                                  AND (ib.on_hand - ib.reserved) > 0
                            )
                    """);
        }

        sql.append("""
                  )
                ORDER BY distance ASC
                """);

        return jdbcTemplate.query(
                sql.toString(),
                (rs, rowNum) -> new SimilarityMatch(rs.getLong("product_id"), rs.getDouble("distance")),
                params.toArray());
    }

    public record SearchFilter(
            BigDecimal minPrice,
            BigDecimal maxPrice,
            String category,
            String color,
            Boolean inStock) {

        public static SearchFilter empty() {
            return new SearchFilter(null, null, null, null, null);
        }

        public boolean hasCategory() {
            return category != null && !category.isBlank();
        }

        public boolean hasColor() {
            return color != null && !color.isBlank();
        }
    }

    public record SimilarityMatch(long productId, double distance) {}
}
