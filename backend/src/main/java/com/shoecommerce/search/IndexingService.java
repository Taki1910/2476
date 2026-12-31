package com.shoecommerce.search;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Tạo và cập nhật vector embedding cho sản phẩm trong bảng dbo.product_embedding.
 * Sử dụng content_hash (SHA-256) và tên model để tránh gọi lại API khi dữ liệu không đổi.
 */
@Service
public class IndexingService {

    private static final List<Path> LOCAL_IMAGE_ROOTS = List.of(
            Path.of("frontend", "public"),
            Path.of("..", "frontend", "public"),
            Path.of("backend", "src", "main", "resources", "static"),
            Path.of("src", "main", "resources", "static"));

    private final EmbeddingClient embeddingClient;
    private final ProductEmbeddingRepository embeddingRepository;
    private final JdbcTemplate jdbcTemplate;

    public IndexingService(
            EmbeddingClient embeddingClient,
            ProductEmbeddingRepository embeddingRepository,
            JdbcTemplate jdbcTemplate) {
        this.embeddingClient = embeddingClient;
        this.embeddingRepository = embeddingRepository;
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * Backfill / cập nhật toàn bộ sản phẩm trong catalog_product.
     * Nếu một sản phẩm bị lỗi khi gọi AI thì ghi nhận failed và tiếp tục các sản phẩm còn lại.
     */
    public ReindexSummary reindexAll() {
        List<ProductIndexRow> products = loadProducts(null);
        Map<Long, Set<String>> colorsByProduct = loadColorsByProduct(null);
        return indexRows(products, colorsByProduct);
    }

    /**
     * Tạo hoặc cập nhật embedding cho một sản phẩm cụ thể.
     */
    public ReindexSummary reindexProduct(long productId) {
        List<ProductIndexRow> products = loadProducts(productId);
        Map<Long, Set<String>> colorsByProduct = loadColorsByProduct(productId);
        return indexRows(products, colorsByProduct);
    }

    private ReindexSummary indexRows(List<ProductIndexRow> products, Map<Long, Set<String>> colorsByProduct) {
        int indexedText = 0;
        int indexedImage = 0;
        int skipped = 0;
        int failed = 0;
        List<String> imageWarnings = new ArrayList<>();
        String model = embeddingClient.modelName();

        for (ProductIndexRow product : products) {
            Set<String> colors = colorsByProduct.getOrDefault(product.id(), Set.of());
            String canonicalText = buildProductText(product, colors);
            String textHash = sha256(canonicalText.getBytes(StandardCharsets.UTF_8));

            // 1. Indexing TEXT embedding
            try {
                Optional<String> existingHash = embeddingRepository.findContentHash(product.id(), EmbeddingKind.TEXT, model);
                if (existingHash.isPresent() && textHash.equalsIgnoreCase(existingHash.get().trim())) {
                    skipped++;
                } else {
                    List<Double> vector = embeddingClient.embedText(canonicalText);
                    embeddingRepository.upsert(product.id(), EmbeddingKind.TEXT, vector, model, textHash);
                    indexedText++;
                }
            } catch (RuntimeException ex) {
                failed++;
            }

            // 2. Indexing IMAGE embedding (chỉ xử lý nếu primary_image trỏ tới file JPEG/PNG cục bộ)
            String imageWarning = diagnoseImage(product.primaryImage());
            Optional<LocalImage> localImage = imageWarning == null ? resolveLocalImage(product.primaryImage()) : Optional.empty();
            if (localImage.isEmpty()) {
                String reason = imageWarning != null
                        ? imageWarning
                        : "không tìm thấy file ảnh cục bộ hoặc vượt quá 5 MB";
                imageWarnings.add(product.name() + ": " + reason);
                continue;
            }
            try {
                LocalImage img = localImage.get();
                String imageHash = sha256(img.bytes());
                Optional<String> existingImageHash = embeddingRepository.findContentHash(product.id(), EmbeddingKind.IMAGE, model);
                if (existingImageHash.isPresent() && imageHash.equalsIgnoreCase(existingImageHash.get().trim())) {
                    skipped++;
                } else {
                    List<Double> vector = embeddingClient.embedImage(img.bytes(), img.mimeType());
                    embeddingRepository.upsert(product.id(), EmbeddingKind.IMAGE, vector, model, imageHash);
                    indexedImage++;
                }
            } catch (RuntimeException ex) {
                failed++;
            }
        }

        return new ReindexSummary(indexedText, indexedImage, skipped, failed, List.copyOf(imageWarnings));
    }

    private List<ProductIndexRow> loadProducts(Long productId) {
        String baseSelect = """
                SELECT p.id, p.name, p.category, p.collection, p.primary_image,
                       p.upper_construction, p.cut_profile, p.primary_sole_profile,
                       f.fit_tendency, f.width_profile,
                       p.intended_use, p.primary_surface
                FROM dbo.catalog_product p
                LEFT JOIN dbo.catalog_shoe_fit_profile f ON f.product_id = p.id
                """;
        if (productId == null) {
            return jdbcTemplate.query(
                    baseSelect + "ORDER BY p.id ASC",
                    (rs, rowNum) -> mapProductRow(rs));
        }
        return jdbcTemplate.query(
                baseSelect + "WHERE p.id = ?",
                (rs, rowNum) -> mapProductRow(rs),
                productId);
    }

    private ProductIndexRow mapProductRow(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new ProductIndexRow(
                rs.getLong("id"),
                rs.getString("name"),
                rs.getString("category"),
                rs.getString("collection"),
                rs.getString("primary_image"),
                rs.getString("upper_construction"),
                rs.getString("cut_profile"),
                rs.getString("primary_sole_profile"),
                rs.getString("fit_tendency"),
                rs.getString("width_profile"),
                rs.getString("intended_use"),
                rs.getString("primary_surface"));
    }

    private Map<Long, Set<String>> loadColorsByProduct(Long productId) {
        String sql = productId == null
                ? """
                        SELECT DISTINCT product_id, color
                        FROM dbo.catalog_product_variant
                        WHERE color IS NOT NULL AND LTRIM(RTRIM(color)) <> ''
                        ORDER BY product_id, color
                        """
                : """
                        SELECT DISTINCT product_id, color
                        FROM dbo.catalog_product_variant
                        WHERE product_id = ? AND color IS NOT NULL AND LTRIM(RTRIM(color)) <> ''
                        ORDER BY product_id, color
                        """;
        Map<Long, Set<String>> result = new LinkedHashMap<>();
        if (productId == null) {
            jdbcTemplate.query(sql, rs -> {
                result.computeIfAbsent(rs.getLong("product_id"), ignored -> new LinkedHashSet<>())
                        .add(rs.getString("color").trim());
            });
        } else {
            jdbcTemplate.query(sql, rs -> {
                result.computeIfAbsent(rs.getLong("product_id"), ignored -> new LinkedHashSet<>())
                        .add(rs.getString("color").trim());
            }, productId);
        }
        return result;
    }

    static String buildProductText(ProductIndexRow product, Set<String> colors) {
        StringBuilder sb = new StringBuilder();
        sb.append("Sản phẩm: ").append(product.name());
        appendPart(sb, "Danh mục", product.category());
        appendPart(sb, "Bộ sưu tập", product.collection());
        if (colors != null && !colors.isEmpty()) {
            sb.append(" | Màu sắc: ").append(String.join(", ", colors));
        }
        appendPart(sb, "Chất liệu", labelUpperConstruction(product.upperConstruction()));
        appendPart(sb, "Cổ giày", labelCutProfile(product.cutProfile()));
        appendPart(sb, "Loại đế", labelSoleProfile(product.primarySoleProfile()));
        appendPart(sb, "Phom giày", buildFitLabel(product.fitTendency(), product.widthProfile()));
        appendPart(sb, "Dịp sử dụng", labelIntendedUse(product.intendedUse()));
        appendPart(sb, "Mặt đường phù hợp", labelPrimarySurface(product.primarySurface()));
        return sb.toString();
    }

    private static void appendPart(StringBuilder sb, String label, String value) {
        if (value != null && !value.isBlank()) {
            sb.append(" | ").append(label).append(": ").append(value.trim());
        }
    }

    private static String labelUpperConstruction(String code) {
        if (code == null || code.isBlank()) return null;
        return switch (code.trim().toUpperCase(Locale.ROOT)) {
            case "SYNTHETIC_LEATHER" -> "da tổng hợp";
            case "CANVAS_TEXTILE" -> "vải canvas";
            case "MESH_TEXTILE" -> "vải lưới thoáng khí";
            case "KNIT_TEXTILE" -> "vải dệt knit ôm chân";
            case "WOVEN_TEXTILE" -> "vải dệt woven bền chắc";
            case "MESH_TEXTILE_WITH_SYNTHETIC_OVERLAYS" -> "vải lưới kết hợp phủ da tổng hợp";
            default -> code.trim();
        };
    }

    private static String labelCutProfile(String code) {
        if (code == null || code.isBlank()) return null;
        return switch (code.trim().toUpperCase(Locale.ROOT)) {
            case "LOW_TOP" -> "cổ thấp";
            case "MID_TOP" -> "cổ lửng";
            case "HIGH_TOP" -> "cổ cao";
            default -> code.trim();
        };
    }

    private static String labelSoleProfile(String code) {
        if (code == null || code.isBlank()) return null;
        return switch (code.trim().toUpperCase(Locale.ROOT)) {
            case "CUPSOLE" -> "đế cupsole bằng chắc chắn";
            case "FLEX_GROOVED" -> "đế rãnh dẻo linh hoạt";
            case "LUGGED" -> "đế gai bám đường địa hình";
            default -> code.trim();
        };
    }

    private static String buildFitLabel(String fitTendency, String widthProfile) {
        String fit = null;
        if (fitTendency != null && !fitTendency.isBlank()) {
            fit = switch (fitTendency.trim().toUpperCase(Locale.ROOT)) {
                case "TRUE_TO_SIZE" -> "chuẩn size";
                case "RUNS_SMALL" -> "phom hơi nhỏ";
                case "RUNS_LARGE" -> "phom hơi rộng";
                default -> fitTendency.trim();
            };
        }
        String width = null;
        if (widthProfile != null && !widthProfile.isBlank()) {
            width = switch (widthProfile.trim().toUpperCase(Locale.ROOT)) {
                case "NARROW" -> "bề ngang hẹp";
                case "REGULAR" -> "bề ngang vừa";
                case "WIDE" -> "bề ngang rộng cho chân bè";
                default -> widthProfile.trim();
            };
        }
        if (fit != null && width != null) return fit + ", " + width;
        return fit != null ? fit : width;
    }

    private static String labelIntendedUse(String code) {
        if (code == null || code.isBlank()) return null;
        return switch (code.trim().toUpperCase(Locale.ROOT)) {
            case "CASUAL_DAILY" -> "đi hằng ngày, dạo phố";
            case "ROAD_RUNNING" -> "chạy bộ đường nhựa";
            case "TRAIL_RUNNING" -> "chạy địa hình đường mòn";
            case "TRAIL_WALKING" -> "đi bộ dã ngoại đường mòn";
            default -> code.trim();
        };
    }

    private static String labelPrimarySurface(String code) {
        if (code == null || code.isBlank()) return null;
        return switch (code.trim().toUpperCase(Locale.ROOT)) {
            case "SMOOTH_HARD_SURFACE" -> "mặt đường phẳng";
            case "ROAD_TRACK" -> "đường nhựa, sân chạy";
            case "MIXED_TRAIL" -> "đường mòn hỗn hợp, đất đá";
            default -> code.trim();
        };
    }

    static String sha256(byte[] content) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(content));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("Không tìm thấy thuật toán SHA-256.", ex);
        }
    }

    private String diagnoseImage(String primaryImage) {
        if (primaryImage == null || primaryImage.isBlank()) {
            return "thiếu primary_image";
        }
        String normalized = primaryImage.trim();
        if (normalized.startsWith("http://") || normalized.startsWith("https://") || normalized.contains("..")) {
            return "chỉ hỗ trợ đường dẫn file ảnh cục bộ";
        }
        String lower = normalized.toLowerCase(Locale.ROOT);
        if (!lower.endsWith(".jpg") && !lower.endsWith(".jpeg") && !lower.endsWith(".png")) {
            return "định dạng chưa hỗ trợ (cần .jpg/.jpeg/.png cục bộ)";
        }
        return null;
    }

    private Optional<LocalImage> resolveLocalImage(String primaryImage) {
        if (primaryImage == null || primaryImage.isBlank()) {
            return Optional.empty();
        }
        String normalized = primaryImage.trim();
        if (normalized.startsWith("http://") || normalized.startsWith("https://") || normalized.contains("..")) {
            return Optional.empty();
        }
        String lower = normalized.toLowerCase(Locale.ROOT);
        String mimeType;
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) {
            mimeType = "image/jpeg";
        } else if (lower.endsWith(".png")) {
            mimeType = "image/png";
        } else {
            return Optional.empty();
        }

        String relative = normalized.startsWith("/") ? normalized.substring(1) : normalized;
        for (Path root : LOCAL_IMAGE_ROOTS) {
            Path candidate = root.resolve(relative).normalize();
            if (!candidate.startsWith(root.normalize()) || !Files.isRegularFile(candidate)) {
                continue;
            }
            try {
                byte[] bytes = Files.readAllBytes(candidate);
                if (bytes.length == 0 || bytes.length > SearchService.MAX_IMAGE_BYTES) {
                    return Optional.empty();
                }
                return Optional.of(new LocalImage(bytes, mimeType));
            } catch (IOException ex) {
                return Optional.empty();
            }
        }
        return Optional.empty();
    }

    record ProductIndexRow(
            long id,
            String name,
            String category,
            String collection,
            String primaryImage,
            String upperConstruction,
            String cutProfile,
            String primarySoleProfile,
            String fitTendency,
            String widthProfile,
            String intendedUse,
            String primarySurface) {}

    private record LocalImage(byte[] bytes, String mimeType) {}

    public record ReindexSummary(int indexedText, int indexedImage, int skipped, int failed, List<String> imageWarnings) {}
}
