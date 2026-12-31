package com.shoecommerce.search;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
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
        int safeLimit = Math.max(1, Math.min(limit, 50));
        String sql = """
                SELECT TOP (?)
                    pe.product_id,
                    VECTOR_DISTANCE('cosine', pe.embedding, CAST(CAST(? AS NVARCHAR(MAX)) AS VECTOR(768))) AS distance
                FROM dbo.product_embedding pe
                WHERE pe.kind = ?
                  AND EXISTS (
                      SELECT 1
                      FROM dbo.catalog_product_variant v
                      JOIN dbo.pricing_variant_price p ON p.variant_id = v.id
                      WHERE v.product_id = pe.product_id
                        AND v.lifecycle_status = 'PUBLISHED'
                        AND p.valid_from <= ?
                        AND (p.valid_to IS NULL OR p.valid_to > ?)
                  )
                ORDER BY distance ASC
                """;
        return jdbcTemplate.query(
                sql,
                (rs, rowNum) -> new SimilarityMatch(rs.getLong("product_id"), rs.getDouble("distance")),
                safeLimit,
                queryVector.toString(),
                kind.name(),
                at,
                at);
    }

    public record SimilarityMatch(long productId, double distance) {}
}
