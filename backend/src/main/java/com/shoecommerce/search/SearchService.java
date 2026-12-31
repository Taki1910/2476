package com.shoecommerce.search;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Nghiệp vụ tìm kiếm sản phẩm bằng ảnh (Visual Search) và mô tả (Semantic Search).
 * Kiểm tra định dạng, kích thước file ở backend và không lưu hay log ảnh khách upload.
 */
@Service
public class SearchService {

    private static final Logger log = LoggerFactory.getLogger(SearchService.class);

    public static final int DEFAULT_TOP_K = 8;
    public static final long MAX_IMAGE_BYTES = 5L * 1024 * 1024; // 5 MB
    public static final int MAX_QUERY_LENGTH = 300;
    private static final Set<String> ALLOWED_MIME_TYPES = Set.of("image/jpeg", "image/png");

    private final EmbeddingClient embeddingClient;
    private final ProductEmbeddingRepository embeddingRepository;
    private final JdbcTemplate jdbcTemplate;
    private final Clock clock;
    private final QueryRewriteClient queryRewriteClient;
    private final Double textMaxDistance;

    public SearchService(
            EmbeddingClient embeddingClient,
            ProductEmbeddingRepository embeddingRepository,
            JdbcTemplate jdbcTemplate,
            Clock clock) {
        this(embeddingClient, embeddingRepository, jdbcTemplate, clock, null, (Double) null);
    }

    @Autowired
    public SearchService(
            EmbeddingClient embeddingClient,
            ProductEmbeddingRepository embeddingRepository,
            JdbcTemplate jdbcTemplate,
            Clock clock,
            @Autowired(required = false) QueryRewriteClient queryRewriteClient,
            @Value("${shoecommerce.search.text-max-distance:}") String textMaxDistanceRaw) {
        this.embeddingClient = embeddingClient;
        this.embeddingRepository = embeddingRepository;
        this.jdbcTemplate = jdbcTemplate;
        this.clock = clock;
        this.queryRewriteClient = queryRewriteClient;
        this.textMaxDistance = parseOptionalMaxDistance(textMaxDistanceRaw);
    }

    SearchService(
            EmbeddingClient embeddingClient,
            ProductEmbeddingRepository embeddingRepository,
            JdbcTemplate jdbcTemplate,
            Clock clock,
            QueryRewriteClient queryRewriteClient,
            Double textMaxDistance) {
        this.embeddingClient = embeddingClient;
        this.embeddingRepository = embeddingRepository;
        this.jdbcTemplate = jdbcTemplate;
        this.clock = clock;
        this.queryRewriteClient = queryRewriteClient;
        this.textMaxDistance = (textMaxDistance != null && textMaxDistance > 0.0) ? textMaxDistance : null;
    }

    private static Double parseOptionalMaxDistance(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        double value = Double.parseDouble(raw.trim());
        return value > 0.0 ? value : null;
    }

    /**
     * Tìm tối đa 8 mẫu giày giống nhất với ảnh khách upload.
     */
    public List<SearchProductResult> searchByImage(MultipartFile file, int limit) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("Vui lòng chọn ảnh giày (JPEG hoặc PNG).");
        }
        String contentType = file.getContentType();
        if (contentType == null || !ALLOWED_MIME_TYPES.contains(contentType.toLowerCase())) {
            throw new IllegalArgumentException("Chỉ chấp nhận ảnh định dạng JPEG hoặc PNG.");
        }
        if (file.getSize() > MAX_IMAGE_BYTES) {
            throw new IllegalArgumentException("Dung lượng ảnh tối đa là 5 MB.");
        }

        byte[] imageBytes;
        try {
            imageBytes = file.getBytes();
        } catch (IOException ex) {
            throw new IllegalArgumentException("Không thể đọc dữ liệu ảnh upload.", ex);
        }

        int safeLimit = sanitizeLimit(limit);
        List<Double> queryVector = embeddingClient.embedImage(imageBytes, contentType.toLowerCase());
        List<ProductEmbeddingRepository.SimilarityMatch> matches =
                embeddingRepository.findNearest(EmbeddingKind.IMAGE, queryVector, safeLimit, nowUtc());
        return hydrateProducts(matches);
    }

    /**
     * Tìm tối đa 8 mẫu giày phù hợp nhất với câu mô tả nhu cầu của khách.
     */
    public List<SearchProductResult> searchByText(String query, int limit) {
        return searchByText(query, limit, ProductEmbeddingRepository.SearchFilter.empty());
    }

    /**
     * Hybrid semantic search:
     * 1) Chuẩn hóa truy vấn & bóc tách filter bằng QueryRewriteClient (fail-safe về câu gốc).
     * 2) Filter người dùng truyền tường minh luôn được ưu tiên hơn filter AI đề xuất.
     * 3) Lọc SQL tất định + xếp hạng Cosine + loại kết quả vượt ngưỡng textMaxDistance.
     */
    public List<SearchProductResult> searchByText(
            String query,
            int limit,
            ProductEmbeddingRepository.SearchFilter explicitFilter) {
        if (query == null || query.isBlank()) {
            throw new IllegalArgumentException("Vui lòng nhập mô tả sản phẩm cần tìm.");
        }
        String trimmed = query.trim();
        if (trimmed.length() > MAX_QUERY_LENGTH) {
            throw new IllegalArgumentException("Câu tìm kiếm tối đa " + MAX_QUERY_LENGTH + " ký tự.");
        }

        int safeLimit = sanitizeLimit(limit);
        QueryRewriteClient.RewrittenQuery rewritten = safeRewrite(trimmed);
        ProductEmbeddingRepository.SearchFilter mergedFilter = mergeFilters(explicitFilter, rewritten);

        List<Double> queryVector = embeddingClient.embedText(rewritten.cleanQuery());
        List<ProductEmbeddingRepository.SimilarityMatch> matches =
                embeddingRepository.findNearest(
                        EmbeddingKind.TEXT,
                        queryVector,
                        safeLimit,
                        nowUtc(),
                        mergedFilter,
                        textMaxDistance);

        if (matches.isEmpty()) {
            log.info("Semantic search returned no matches (rawQuery='{}', cleanQuery='{}', maxDistance={})",
                    trimmed, rewritten.cleanQuery(), textMaxDistance);
        }
        return hydrateProducts(matches);
    }

    private QueryRewriteClient.RewrittenQuery safeRewrite(String rawQuery) {
        if (queryRewriteClient == null) {
            return QueryRewriteClient.RewrittenQuery.raw(rawQuery);
        }
        try {
            QueryRewriteClient.RewrittenQuery rewritten = queryRewriteClient.rewrite(rawQuery);
            if (rewritten == null || rewritten.cleanQuery() == null || rewritten.cleanQuery().isBlank()) {
                return QueryRewriteClient.RewrittenQuery.raw(rawQuery);
            }
            return rewritten;
        } catch (RuntimeException ex) {
            log.warn("QueryRewriteClient threw unexpected exception, using raw query: {}", ex.getMessage());
            return QueryRewriteClient.RewrittenQuery.raw(rawQuery);
        }
    }

    private ProductEmbeddingRepository.SearchFilter mergeFilters(
            ProductEmbeddingRepository.SearchFilter explicit,
            QueryRewriteClient.RewrittenQuery rewritten) {
        ProductEmbeddingRepository.SearchFilter user =
                explicit == null ? ProductEmbeddingRepository.SearchFilter.empty() : explicit;
        return new ProductEmbeddingRepository.SearchFilter(
                user.minPrice() != null ? user.minPrice() : rewritten.minPrice(),
                user.maxPrice() != null ? user.maxPrice() : rewritten.maxPrice(),
                user.hasCategory() ? user.category() : rewritten.category(),
                user.hasColor() ? user.color() : rewritten.color(),
                user.inStock());
    }

    private LocalDateTime nowUtc() {
        return LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    }

    private int sanitizeLimit(int limit) {
        if (limit <= 0) {
            return DEFAULT_TOP_K;
        }
        return Math.min(limit, 24);
    }

    private List<SearchProductResult> hydrateProducts(List<ProductEmbeddingRepository.SimilarityMatch> matches) {
        if (matches.isEmpty()) {
            return List.of();
        }
        String placeholders = matches.stream()
                .map(m -> "?")
                .collect(Collectors.joining(", "));
        Object[] ids = matches.stream().map(ProductEmbeddingRepository.SimilarityMatch::productId).toArray();

        String sql = """
                SELECT id, public_id, name, category, collection, primary_image
                FROM dbo.catalog_product
                WHERE id IN (%s)
                """.formatted(placeholders);

        List<CatalogRow> rows = jdbcTemplate.query(
                sql,
                (rs, rowNum) -> new CatalogRow(
                        rs.getLong("id"),
                        UUID.fromString(rs.getString("public_id")),
                        rs.getString("name"),
                        rs.getString("category"),
                        rs.getString("collection"),
                        rs.getString("primary_image")),
                ids);

        Map<Long, CatalogRow> byId = rows.stream()
                .collect(Collectors.toMap(CatalogRow::id, Function.identity()));

        return matches.stream()
                .map(match -> {
                    CatalogRow row = byId.get(match.productId());
                    if (row == null) {
                        return null;
                    }
                    return new SearchProductResult(
                            row.id(),
                            row.publicId(),
                            row.name(),
                            row.category(),
                            row.collection(),
                            row.primaryImage(),
                            match.distance());
                })
                .filter(item -> item != null)
                .toList();
    }

    private record CatalogRow(
            long id,
            UUID publicId,
            String name,
            String category,
            String collection,
            String primaryImage) {}

    public record SearchProductResult(
            long productId,
            UUID publicId,
            String name,
            String category,
            String collection,
            String primaryImage,
            double distance) {}
}
