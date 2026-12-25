package com.shoecommerce.catalog;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.shoecommerce.order.CheckoutHoldExpiryService;
import com.shoecommerce.platform.api.ResourceNotFoundException;

@Service
public class StorefrontCatalogService {
    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final CheckoutHoldExpiryService checkoutExpiry;

    public StorefrontCatalogService(JdbcTemplate jdbc, Clock clock,
            CheckoutHoldExpiryService checkoutExpiry) {
        this.jdbc = jdbc;
        this.clock = clock;
        this.checkoutExpiry = checkoutExpiry;
    }

    public List<ProductSummary> browse() {
        return browse(null);
    }

    @Transactional(readOnly = true)
    public Set<UUID> currentProductIds() {
        LocalDateTime at = utc(clock.instant());
        return Set.copyOf(jdbc.query("""
                SELECT DISTINCT products.public_id
                FROM catalog_product products
                JOIN catalog_product_variant variants ON variants.product_id = products.id
                JOIN pricing_variant_price prices ON prices.variant_id = variants.id
                WHERE variants.lifecycle_status = 'PUBLISHED'
                  AND prices.valid_from <= ?
                  AND (prices.valid_to IS NULL OR prices.valid_to > ?)
                """, (rs, row) -> rs.getObject(1, UUID.class), at, at));
    }

    public List<ProductSummary> browse(String query) {
        checkoutExpiry.expireRelevant(null);
        String search = query == null ? "" : query.trim();
        if (search.length() > 80) throw new IllegalArgumentException("Search query is too long");
        LocalDateTime at = utc(clock.instant());
        String filter = search.isBlank() ? "" : """
                      AND (CHARINDEX(?, LOWER(products.name)) > 0
                           OR CHARINDEX(?, LOWER(variants.sku)) > 0
                           OR CHARINDEX(?, LOWER(variants.color)) > 0
                           OR CHARINDEX(?, LOWER(products.category)) > 0)
                """;
        List<Object> parameters = new ArrayList<>();
        if (!search.isBlank()) {
            String term = search.toLowerCase(Locale.ROOT);
            parameters.add(term); parameters.add(term); parameters.add(term); parameters.add(term);
        }
        parameters.add(at); parameters.add(at);
        String sql = """
                WITH visible AS (
                    SELECT products.public_id AS product_public_id, products.name,
                           products.category, products.collection, products.featured,
                           products.new_arrival, products.campaign_eligible,
                           products.merchandising_rank, products.hero_image, products.primary_image,
                           presentation.summary_vi, presentation.summary_en,
                           products.intended_use, products.primary_surface, products.upper_construction,
                           products.cut_profile, products.primary_sole_profile,
                           fit_profiles.fit_tendency, fit_profiles.width_profile,
                           variants.id AS variant_id, prices.amount,
                           CASE WHEN EXISTS (
                               SELECT 1
                               FROM inventory_balance balances
                               JOIN org_location locations ON locations.id = balances.location_id
                               JOIN org_branch branches ON branches.id = locations.branch_id
                               WHERE balances.variant_id = variants.id
                                 AND locations.enabled = 1 AND branches.enabled = 1
                                 AND balances.on_hand > balances.reserved
                           ) THEN 1 ELSE 0 END AS available
                    FROM catalog_product products
                    JOIN catalog_product_variant variants ON variants.product_id = products.id
                    JOIN pricing_variant_price prices ON prices.variant_id = variants.id
                    LEFT JOIN product_presentation_revision presentation
                      ON presentation.product_id = products.id AND presentation.status = 'PUBLISHED'
                    LEFT JOIN catalog_shoe_fit_profile fit_profiles ON fit_profiles.product_id = products.id
                    WHERE variants.lifecycle_status = 'PUBLISHED'
                """ + filter + """
                      AND prices.valid_from <= ?
                      AND (prices.valid_to IS NULL OR prices.valid_to > ?)
                )
                SELECT product_public_id, name, category, collection, featured, new_arrival,
                       campaign_eligible, merchandising_rank, hero_image, primary_image,
                       summary_vi, summary_en, intended_use, primary_surface, upper_construction,
                       cut_profile, primary_sole_profile, fit_tendency, width_profile,
                       COUNT_BIG(*) AS variant_count,
                       SUM(available) AS available_variant_count, MIN(amount) AS from_amount
                FROM visible
                GROUP BY product_public_id, name, category, collection, featured, new_arrival,
                         campaign_eligible, merchandising_rank, hero_image, primary_image,
                         summary_vi, summary_en, intended_use, primary_surface, upper_construction,
                         cut_profile, primary_sole_profile, fit_tendency, width_profile
                ORDER BY merchandising_rank, name, product_public_id
                """;
        Map<UUID, List<String>> sizesByProduct = availableSizesByProduct(at);
        Map<UUID, ActiveItemRule> promotionsByProduct = activeItemPromotions(at, null);
        return jdbc.query(sql, (rs, row) -> {
                        UUID productId = UUID.fromString(rs.getString("product_public_id"));
                        long fromAmount = rs.getLong("from_amount");
                        return new ProductSummary(
                                productId,
                                rs.getString("name"),
                                rs.getString("category"),
                                rs.getString("collection"),
                                rs.getBoolean("featured"),
                                rs.getBoolean("new_arrival"),
                                rs.getBoolean("campaign_eligible"),
                                rs.getInt("merchandising_rank"),
                                rs.getString("hero_image"),
                                rs.getString("primary_image"),
                                rs.getLong("variant_count"),
                                rs.getLong("available_variant_count"),
                                fromAmount,
                                presentation(rs.getString("summary_vi"), rs.getString("summary_en")),
                                evidence(rs.getString("intended_use"), rs.getString("primary_surface"),
                                        rs.getString("upper_construction"), rs.getString("cut_profile"),
                                        rs.getString("primary_sole_profile")),
                                fitSummary(rs.getString("fit_tendency"), rs.getString("width_profile")),
                                sizesByProduct.getOrDefault(productId, List.of()),
                                activePromotionFor(promotionsByProduct.get(productId), fromAmount));
                }, parameters.toArray());
    }

    public List<StylingCandidate> stylingCandidates(UUID excludedProductId) {
        checkoutExpiry.expireRelevant(null);
        LocalDateTime at = utc(clock.instant());
        return jdbc.query("""
                SELECT TOP (12) products.public_id, products.name, products.category, stats.from_amount,
                       COALESCE(products.primary_image, products.hero_image) AS image
                FROM catalog_product products
                CROSS APPLY (
                    SELECT MIN(prices.amount) AS from_amount, MAX(stock.available) AS available
                    FROM catalog_product_variant variants
                    JOIN pricing_variant_price prices ON prices.variant_id = variants.id
                    OUTER APPLY (
                        SELECT TOP (1) 1 AS available
                        FROM inventory_balance balances
                        JOIN org_location locations ON locations.id = balances.location_id
                        JOIN org_branch branches ON branches.id = locations.branch_id
                        WHERE balances.variant_id = variants.id
                          AND locations.enabled = 1 AND branches.enabled = 1
                          AND balances.on_hand > balances.reserved
                    ) stock
                    WHERE variants.product_id = products.id
                      AND variants.lifecycle_status = 'PUBLISHED'
                      AND prices.valid_from <= ?
                      AND (prices.valid_to IS NULL OR prices.valid_to > ?)
                ) stats
                WHERE products.public_id <> ? AND stats.available = 1
                ORDER BY products.merchandising_rank, products.name, products.public_id
                """, (rs, row) -> new StylingCandidate(rs.getObject("public_id", UUID.class), rs.getString("name"),
                rs.getString("category"), rs.getLong("from_amount"), rs.getString("image")), at, at, excludedProductId);
    }

    public record StylingCandidate(UUID id, String name, String category, long fromAmount, String image) { }

    public DiscoveryResponse discover(String query) {
        String search = query == null ? "" : query.trim();
        if (search.length() > 80) throw new IllegalArgumentException("Search query is too long");
        List<ProductSummary> products = browse();
        Map<UUID, ProductSummary> byId = products.stream().collect(Collectors.toMap(ProductSummary::id,
                product -> product, (first, ignored) -> first, LinkedHashMap::new));
        CatalogDiscovery.QueryIntent intent = CatalogDiscovery.interpret(search);
        CatalogDiscovery.Outcome outcome = CatalogDiscovery.rank(intent, discoveryDocuments(byId));
        return new DiscoveryResponse(search, summaries(outcome.resultIds(), byId),
                summaries(outcome.suggestionIds(), byId), new InterpretedQuery(intent.colorFamilies(),
                        intent.categories(), intent.maximumPrice(), intent.sku() != null, intent.sizes()));
    }

    public List<BranchAvailability> branches(UUID productId, UUID variantId) {
        checkoutExpiry.expireForVariant(variantId);
        Instant now = clock.instant();
        LocalDateTime at = utc(now);
        return jdbc.query("""
                SELECT b.public_id, b.name, b.opens_at, b.closes_at,
                       CASE WHEN EXISTS (
                           SELECT 1 FROM inventory_balance i
                           JOIN org_location l ON l.id = i.location_id
                           WHERE l.branch_id = b.id AND l.enabled = 1 AND l.show_branch_stock = 1
                             AND i.variant_id = v.id AND i.on_hand > i.reserved
                       ) THEN 1 ELSE 0 END AS available
                FROM catalog_product_variant v
                JOIN catalog_product p ON p.id = v.product_id
                LEFT JOIN org_branch b ON b.enabled = 1
                     AND EXISTS (SELECT 1 FROM org_location floor
                                 WHERE floor.branch_id = b.id AND floor.enabled = 1 AND floor.show_branch_stock = 1)
                WHERE p.public_id = ? AND v.public_id = ? AND v.lifecycle_status = 'PUBLISHED'
                  AND EXISTS (SELECT 1 FROM pricing_variant_price price WHERE price.variant_id = v.id
                              AND price.valid_from <= ? AND (price.valid_to IS NULL OR price.valid_to > ?))
                ORDER BY b.name, b.public_id
                """, rs -> {
                    if (!rs.next()) throw new ResourceNotFoundException("STOREFRONT_VARIANT_NOT_FOUND", "Variant not found.");
                    List<BranchAvailability> result = new ArrayList<>();
                    do {
                        UUID branchId = rs.getObject("public_id", UUID.class);
                        if (branchId != null) result.add(BranchAvailability.at(branchId, rs.getString("name"),
                                rs.getBoolean("available"), rs.getTime("opens_at").toLocalTime(),
                                rs.getTime("closes_at").toLocalTime(), now));
                    } while (rs.next());
                    return result;
                }, productId, variantId, at, at);
    }

    public ProductDetail detail(UUID productId) {
        checkoutExpiry.expireRelevant(productId);
        LocalDateTime at = utc(clock.instant());
        List<VariantView> variants = jdbc.query("""
                SELECT products.public_id AS product_public_id, products.name,
                       variants.public_id AS variant_public_id, variants.sku, variants.size, variants.color,
                       prices.amount,
                       CASE WHEN EXISTS (
                           SELECT 1
                           FROM inventory_balance balances
                           JOIN org_location locations ON locations.id = balances.location_id
                           JOIN org_branch branches ON branches.id = locations.branch_id
                           WHERE balances.variant_id = variants.id
                             AND locations.enabled = 1 AND branches.enabled = 1
                             AND balances.on_hand > balances.reserved
                       ) THEN 'AVAILABLE' ELSE 'UNAVAILABLE' END AS availability
                FROM catalog_product products
                JOIN catalog_product_variant variants ON variants.product_id = products.id
                JOIN pricing_variant_price prices ON prices.variant_id = variants.id
                WHERE products.public_id = ?
                  AND variants.lifecycle_status = 'PUBLISHED'
                  AND prices.valid_from <= ?
                  AND (prices.valid_to IS NULL OR prices.valid_to > ?)
                ORDER BY
                    CASE WHEN TRY_CONVERT(DECIMAL(10,2), variants.size) IS NULL THEN 1 ELSE 0 END,
                    TRY_CONVERT(DECIMAL(10,2), variants.size),
                    variants.size, variants.color, variants.public_id
                """, (rs, row) -> new VariantView(
                        UUID.fromString(rs.getString("variant_public_id")),
                        rs.getString("sku"),
                        rs.getString("size"),
                        rs.getString("color"),
                        rs.getString("availability"),
                        rs.getLong("amount")), productId, at, at);
        if (variants.isEmpty()) throw new ResourceNotFoundException("STOREFRONT_PRODUCT_NOT_FOUND", "Product not found.");
        ProductMetadata metadata = jdbc.queryForObject("""
                SELECT name, category, collection, featured, new_arrival, campaign_eligible,
                       merchandising_rank, hero_image, primary_image,
                       presentation.summary_vi, presentation.summary_en,
                       products.intended_use, products.primary_surface, products.upper_construction,
                       products.cut_profile, products.primary_sole_profile,
                        CASE WHEN EXISTS (
                            SELECT 1 FROM catalog_shoe_fit_profile fit_profiles
                            WHERE fit_profiles.product_id = products.id
                              AND NOT EXISTS (
                                  SELECT 1 FROM catalog_product_variant variants
                                  WHERE variants.product_id = products.id
                                    AND variants.lifecycle_status = 'PUBLISHED'
                                    AND NOT EXISTS (
                                        SELECT 1 FROM catalog_shoe_fit_size_range size_ranges
                                        WHERE size_ranges.profile_id = fit_profiles.id AND size_ranges.size_label = variants.size
                                    )
                              )
                        ) THEN 1 ELSE 0 END AS fit_supported
                FROM catalog_product products
                LEFT JOIN product_presentation_revision presentation
                  ON presentation.product_id = products.id AND presentation.status = 'PUBLISHED'
                WHERE products.public_id = ?
                """, (rs, row) -> new ProductMetadata(rs.getString("name"), rs.getString("category"),
                        rs.getString("collection"), rs.getBoolean("featured"), rs.getBoolean("new_arrival"),
                        rs.getBoolean("campaign_eligible"), rs.getInt("merchandising_rank"),
                        rs.getString("hero_image"), rs.getString("primary_image"), rs.getBoolean("fit_supported"),
                        presentation(rs.getString("summary_vi"), rs.getString("summary_en")),
                        evidence(rs.getString("intended_use"), rs.getString("primary_surface"),
                                rs.getString("upper_construction"), rs.getString("cut_profile"),
                                rs.getString("primary_sole_profile"))), productId);

        long minimum = variants.stream().mapToLong(VariantView::amount).min().orElseThrow();
        long maximum = variants.stream().mapToLong(VariantView::amount).max().orElseThrow();
        PriceSummary pricing = new PriceSummary(minimum == maximum ? "SINGLE" : "RANGE",
                minimum, maximum, "VND");

        List<MediaView> media = new ArrayList<>();
        String primaryImage = trimmed(metadata.primaryImage());
        String heroImage = trimmed(metadata.heroImage());
        if (primaryImage != null) media.add(new MediaView(primaryImage, media.size(), metadata.name()));
        if (heroImage != null && !heroImage.equals(primaryImage)) {
            media.add(new MediaView(heroImage, media.size(), metadata.name()));
        }

        FitGuidance fitGuidance = fitGuidance(productId, variants, metadata.fitSupported());
        FitSummary resolvedFitSummary = fitGuidance != null
                ? new FitSummary(fitGuidance.fitTendency(), fitGuidance.widthProfile())
                : fitSummary(productId);
        ActivePromotion activePromotion = activePromotionFor(activeItemPromotions(at, productId).get(productId), pricing.minimumAmount());
        return new ProductDetail(productId, metadata.name(), metadata.category(), metadata.collection(),
                metadata.featured(), metadata.newArrival(), metadata.campaignEligible(),
                metadata.merchandisingRank(), metadata.heroImage(), metadata.primaryImage(), metadata.fitSupported(), variants,
                ProductOptionProjector.project(variants), pricing, List.copyOf(media), fitGuidance,
                metadata.presentation(), metadata.evidence(), resolvedFitSummary, activePromotion);
    }

    @Transactional(readOnly = true)
    public ShippingBenefit shippingBenefits() {
        LocalDateTime at = utc(clock.instant());
        List<ShippingBenefit> rows = jdbc.query("""
                SELECT TOP 1 p.minimum_spend_amount, p.name
                FROM promotion p
                JOIN promotion_family f ON f.public_id = p.family_public_id
                WHERE f.acquisition_mode = 'AUTOMATIC'
                  AND p.layer = 'SHIPPING'
                  AND p.effect_type = 'FREE_SHIPPING'
                  AND p.status = 'PUBLISHED'
                  AND p.valid_from <= ?
                  AND (p.valid_to IS NULL OR p.valid_to > ?)
                  AND (p.global_usage_limit IS NULL OR (
                      SELECT COUNT_BIG(*) FROM promotion_redemption r
                      WHERE r.promotion_revision_public_id = p.public_id
                        AND r.status IN ('RESERVED', 'REDEEMED')
                  ) < p.global_usage_limit)
                ORDER BY p.priority DESC, p.public_id ASC
                """, (rs, row) -> {
                    long min = rs.getLong(1);
                    Long threshold = rs.wasNull() ? 0L : min;
                    return new ShippingBenefit(threshold, rs.getString(2));
                }, at, at);
        return rows.isEmpty() ? new ShippingBenefit(null, null) : rows.getFirst();
    }

    @Transactional(readOnly = true)
    public FitSummary fitSummary(UUID productId) {
        List<FitSummary> fits = jdbc.query("""
                SELECT fit_profiles.fit_tendency, fit_profiles.width_profile
                FROM catalog_shoe_fit_profile fit_profiles
                JOIN catalog_product products ON products.id = fit_profiles.product_id
                WHERE products.public_id = ?
                """, (rs, row) -> new FitSummary(rs.getString(1), rs.getString(2)), productId);
        return fits.isEmpty() ? null : fits.getFirst();
    }

    @Transactional(readOnly = true)
    public Map<UUID, FitSummary> fitSummaries() {
        return jdbc.query("""
                SELECT products.public_id, fit_profiles.fit_tendency, fit_profiles.width_profile
                FROM catalog_shoe_fit_profile fit_profiles
                JOIN catalog_product products ON products.id = fit_profiles.product_id
                ORDER BY products.public_id
                """, (rs, row) -> new FitSummaryRow(rs.getObject(1, UUID.class),
                        new FitSummary(rs.getString(2), rs.getString(3))))
                .stream().collect(Collectors.toMap(FitSummaryRow::productId, FitSummaryRow::fit,
                        (first, ignored) -> first, LinkedHashMap::new));
    }

    public HeroCarousel hero() {
        return new HeroCarousel(browse().stream()
                .map(product -> new HeroProduct(product.id(), product.name(), product.category(), product.collection(),
                        product.heroImage(), product.primaryImage()))
                .toList());
    }

    public record ActivePromotion(String name, String effectType, BigDecimal percentageValue,
            Long fixedAmount, long discountedFromAmount) { }
    public record ShippingBenefit(Long freeShippingThreshold, String promotionName) { }
    public record ProductSummary(UUID id, String name, String category, String collection, boolean featured,
            boolean newArrival, boolean campaignEligible, int merchandisingRank, String heroImage,
            String primaryImage, long variantCount, long availableVariantCount, long fromAmount,
            ProductPresentation presentation, ProductEvidence evidence, FitSummary fitSummary,
            List<String> availableSizes, ActivePromotion activePromotion) {
        public ProductSummary(UUID id, String name, String category, String collection, boolean featured,
                boolean newArrival, boolean campaignEligible, int merchandisingRank, String heroImage,
                String primaryImage, long variantCount, long availableVariantCount, long fromAmount,
                ProductPresentation presentation, ProductEvidence evidence, FitSummary fitSummary,
                List<String> availableSizes) {
            this(id, name, category, collection, featured, newArrival, campaignEligible, merchandisingRank,
                    heroImage, primaryImage, variantCount, availableVariantCount, fromAmount,
                    presentation, evidence, fitSummary, availableSizes, null);
        }
        public ProductSummary(UUID id, String name, String category, String collection, boolean featured,
                boolean newArrival, boolean campaignEligible, int merchandisingRank, String heroImage,
                String primaryImage, long variantCount, long availableVariantCount, long fromAmount,
                ProductPresentation presentation, ProductEvidence evidence, FitSummary fitSummary) {
            this(id, name, category, collection, featured, newArrival, campaignEligible, merchandisingRank,
                    heroImage, primaryImage, variantCount, availableVariantCount, fromAmount,
                    presentation, evidence, fitSummary, List.of(), null);
        }
    }
    public record ProductDetail(UUID id, String name, String category, String collection, boolean featured,
            boolean newArrival, boolean campaignEligible, int merchandisingRank, String heroImage,
            String primaryImage, boolean fitSupported, List<VariantView> variants, List<ColorOption> options,
            PriceSummary pricing, List<MediaView> media, FitGuidance fitGuidance,
            ProductPresentation presentation, ProductEvidence evidence, FitSummary fitSummary,
            ActivePromotion activePromotion) {
        public ProductDetail(UUID id, String name, String category, String collection, boolean featured,
                boolean newArrival, boolean campaignEligible, int merchandisingRank, String heroImage,
                String primaryImage, boolean fitSupported, List<VariantView> variants, List<ColorOption> options,
                PriceSummary pricing, List<MediaView> media, FitGuidance fitGuidance,
                ProductPresentation presentation, ProductEvidence evidence, FitSummary fitSummary) {
            this(id, name, category, collection, featured, newArrival, campaignEligible, merchandisingRank,
                    heroImage, primaryImage, fitSupported, variants, options, pricing, media, fitGuidance,
                    presentation, evidence, fitSummary, null);
        }
    }
    public record DiscoveryResponse(String query, List<ProductSummary> results, List<ProductSummary> suggestions,
            InterpretedQuery interpreted) { }
    public record InterpretedQuery(Set<String> colors, Set<String> categories, Long maximumPrice,
            boolean skuLookup, Set<String> sizes) {
        public InterpretedQuery(Set<String> colors, Set<String> categories, Long maximumPrice, boolean skuLookup) {
            this(colors, categories, maximumPrice, skuLookup, Set.of());
        }
    }
    public record ColorOption(String color, List<SizeOption> sizes) { }
    public record SizeOption(String size, UUID variantId, String sku, String availability, Long amount,
            List<String> availableAlternativeColors) { }
    public record FitSummary(String fitTendency, String widthProfile) { }
    public record LocalizedSummary(String vi, String en) { }
    public record ProductPresentation(LocalizedSummary summary) { }
    public record PriceSummary(String state, long minimumAmount, long maximumAmount, String currency) { }
    public record MediaView(String url, int position, String alt) { }
    public record FitRangeView(String size, BigDecimal minimumFootLengthMm, BigDecimal maximumFootLengthMm,
            BigDecimal minimumFootWidthMm, BigDecimal maximumFootWidthMm) { }
    public record FitGuidance(String sizeSystem, String fitTendency, String widthProfile,
            boolean fitAssistantSupported, List<FitRangeView> ranges) { }
    public record VariantView(UUID id, String sku, String size, String color, String availability, long amount) { }
    public record HeroProduct(UUID id, String name, String category, String collection, String heroImage,
            String primaryImage) { }
    public record HeroCarousel(List<HeroProduct> products) { }
    private record ProductMetadata(String name, String category, String collection, boolean featured,
            boolean newArrival, boolean campaignEligible, int merchandisingRank, String heroImage,
            String primaryImage, boolean fitSupported, ProductPresentation presentation,
            ProductEvidence evidence) { }
    private record FitProfileRow(long id, String sizeSystem, String fitTendency, String widthProfile) { }
    private record FitSummaryRow(UUID productId, FitSummary fit) { }
    private record ActiveItemRule(String name, String effectType, BigDecimal percentageValue, Long fixedAmount) { }
    private record DiscoveryRow(UUID productId, String name, String category, String collection, String color,
            String size, String sku, String intendedUse, String primarySurface, String upperConstruction,
            String cutProfile, String primarySoleProfile, long amount, boolean available,
            int merchandisingRank) { }

    private Map<UUID, ActiveItemRule> activeItemPromotions(LocalDateTime at, UUID productId) {
        record Row(UUID productId, ActiveItemRule rule) { }
        String limit = productId == null ? "" : "TOP (1) ";
        String productFilter = productId == null ? "" : "AND s.product_public_id = ?";
        Object[] arguments = productId == null ? new Object[] { at, at } : new Object[] { at, at, productId };
        List<Row> rows = jdbc.query("""
                SELECT %ss.product_public_id, p.name, p.effect_type, p.percentage_value, p.fixed_amount
                FROM promotion p
                JOIN promotion_family f ON f.public_id = p.family_public_id
                JOIN promotion_product_scope s ON s.promotion_id = p.id
                WHERE f.acquisition_mode = 'AUTOMATIC'
                  AND p.layer = 'ITEM'
                  AND p.status = 'PUBLISHED'
                  AND p.valid_from <= ?
                  AND (p.valid_to IS NULL OR p.valid_to > ?)
                  AND p.effect_type IN ('ITEM_PERCENT', 'ITEM_FIXED')
                  AND (p.buy_quantity IS NULL OR p.buy_quantity <= 1)
                  AND (p.minimum_spend_amount IS NULL OR p.minimum_spend_amount = 0)
                  AND (p.global_usage_limit IS NULL OR (
                      SELECT COUNT_BIG(*) FROM promotion_redemption r
                      WHERE r.promotion_revision_public_id = p.public_id
                        AND r.status IN ('RESERVED', 'REDEEMED')
                  ) < p.global_usage_limit)
                  %s
                ORDER BY p.priority DESC, p.public_id ASC
                """.formatted(limit, productFilter), (rs, row) -> {
                    long fixed = rs.getLong(5);
                    Long fixedAmount = rs.wasNull() ? null : fixed;
                    return new Row(UUID.fromString(rs.getString(1)),
                            new ActiveItemRule(rs.getString(2), rs.getString(3), rs.getBigDecimal(4), fixedAmount));
                }, arguments);
        return rows.stream().collect(Collectors.toMap(Row::productId, Row::rule,
                (first, ignored) -> first, LinkedHashMap::new));
    }

    private static ActivePromotion activePromotionFor(ActiveItemRule rule, long fromAmount) {
        if (rule == null || fromAmount <= 0) return null;
        long discounted = fromAmount;
        if ("ITEM_PERCENT".equals(rule.effectType()) && rule.percentageValue() != null) {
            long discount = BigDecimal.valueOf(fromAmount).multiply(rule.percentageValue())
                    .divide(BigDecimal.valueOf(100), 0, RoundingMode.HALF_UP).longValue();
            discounted = Math.max(0L, fromAmount - discount);
        } else if ("ITEM_FIXED".equals(rule.effectType()) && rule.fixedAmount() != null) {
            discounted = Math.max(0L, fromAmount - rule.fixedAmount());
        }
        return discounted < fromAmount
                ? new ActivePromotion(rule.name(), rule.effectType(), rule.percentageValue(), rule.fixedAmount(), discounted)
                : null;
    }

    private Map<UUID, List<String>> availableSizesByProduct(LocalDateTime at) {
        record SizeRow(UUID productId, String size) { }
        List<SizeRow> rows = jdbc.query("""
                SELECT DISTINCT products.public_id, variants.size, variants.normalized_size
                FROM catalog_product products
                JOIN catalog_product_variant variants ON variants.product_id = products.id
                JOIN pricing_variant_price prices ON prices.variant_id = variants.id
                WHERE variants.lifecycle_status = 'PUBLISHED'
                  AND prices.valid_from <= ?
                  AND (prices.valid_to IS NULL OR prices.valid_to > ?)
                  AND EXISTS (
                      SELECT 1
                      FROM inventory_balance balances
                      JOIN org_location locations ON locations.id = balances.location_id
                      JOIN org_branch branches ON branches.id = locations.branch_id
                      WHERE balances.variant_id = variants.id
                        AND locations.enabled = 1 AND branches.enabled = 1
                        AND balances.on_hand > balances.reserved
                  )
                ORDER BY products.public_id, variants.normalized_size, variants.size
                """, (rs, row) -> new SizeRow(UUID.fromString(rs.getString(1)), rs.getString(2)), at, at);
        return rows.stream().collect(Collectors.groupingBy(SizeRow::productId, LinkedHashMap::new,
                Collectors.mapping(SizeRow::size,
                        Collectors.collectingAndThen(Collectors.toCollection(LinkedHashSet::new), List::copyOf))));
    }

    private List<CatalogDiscovery.SearchDocument> discoveryDocuments(Map<UUID, ProductSummary> byId) {
        LocalDateTime at = utc(clock.instant());
        List<DiscoveryRow> rows = jdbc.query("""
                SELECT products.public_id, products.name, products.category, products.collection,
                       variants.color, variants.size, variants.sku, products.intended_use, products.primary_surface,
                       products.upper_construction, products.cut_profile, products.primary_sole_profile,
                       prices.amount,
                       CASE WHEN EXISTS (
                           SELECT 1 FROM inventory_balance balances
                           JOIN org_location locations ON locations.id = balances.location_id
                           JOIN org_branch branches ON branches.id = locations.branch_id
                           WHERE balances.variant_id = variants.id
                             AND locations.enabled = 1 AND branches.enabled = 1
                             AND balances.on_hand > balances.reserved
                       ) THEN 1 ELSE 0 END AS available,
                       products.merchandising_rank
                FROM catalog_product products
                JOIN catalog_product_variant variants ON variants.product_id = products.id
                JOIN pricing_variant_price prices ON prices.variant_id = variants.id
                WHERE variants.lifecycle_status = 'PUBLISHED'
                  AND prices.valid_from <= ?
                  AND (prices.valid_to IS NULL OR prices.valid_to > ?)
                ORDER BY products.merchandising_rank, products.name, products.public_id, variants.public_id
                """, (rs, row) -> new DiscoveryRow(rs.getObject(1, UUID.class), rs.getString(2),
                        rs.getString(3), rs.getString(4), rs.getString(5), rs.getString(6),
                        rs.getString(7), rs.getString(8), rs.getString(9), rs.getString(10),
                        rs.getString(11), rs.getString(12), rs.getLong(13), rs.getBoolean(14),
                        rs.getInt(15)), at, at);
        return rows.stream().collect(Collectors.groupingBy(DiscoveryRow::productId, LinkedHashMap::new,
                Collectors.toList())).values().stream().map(group -> {
                    DiscoveryRow first = group.getFirst();
                    Set<String> attributes = new LinkedHashSet<>();
                    group.forEach(row -> {
                        add(attributes, row.intendedUse()); add(attributes, row.primarySurface());
                        add(attributes, row.upperConstruction()); add(attributes, row.cutProfile());
                        add(attributes, row.primarySoleProfile());
                    });
                    Set<String> availableSizes = group.stream().filter(DiscoveryRow::available)
                            .map(DiscoveryRow::size).collect(Collectors.toCollection(LinkedHashSet::new));
                    long rawFrom = group.stream().mapToLong(DiscoveryRow::amount).min().orElseThrow();
                    ProductSummary summary = byId.get(first.productId());
                    long effectiveFrom = summary != null && summary.activePromotion() != null
                            ? Math.min(rawFrom, summary.activePromotion().discountedFromAmount())
                            : rawFrom;
                    return new CatalogDiscovery.SearchDocument(first.productId(), first.name(), first.category(),
                            first.collection(), group.stream().map(DiscoveryRow::color)
                                    .collect(Collectors.toCollection(LinkedHashSet::new)),
                            group.stream().map(DiscoveryRow::sku)
                                    .collect(Collectors.toCollection(LinkedHashSet::new)),
                            attributes, availableSizes, effectiveFrom,
                            group.stream().filter(DiscoveryRow::available).count(), first.merchandisingRank());
                }).toList();
    }

    private static List<ProductSummary> summaries(List<UUID> ids, Map<UUID, ProductSummary> products) {
        return ids.stream().map(products::get).filter(java.util.Objects::nonNull).toList();
    }

    private static void add(Set<String> values, String value) {
        if (value != null) values.add(value);
    }

    private FitGuidance fitGuidance(UUID productId, List<VariantView> variants, boolean fitAssistantSupported) {
        List<FitProfileRow> profiles = jdbc.query("""
                SELECT fit_profiles.id, fit_profiles.size_system, fit_profiles.fit_tendency,
                       fit_profiles.width_profile
                FROM catalog_shoe_fit_profile fit_profiles
                JOIN catalog_product products ON products.id = fit_profiles.product_id
                WHERE products.public_id = ?
                """, (rs, row) -> new FitProfileRow(rs.getLong("id"), rs.getString("size_system"),
                        rs.getString("fit_tendency"), rs.getString("width_profile")), productId);
        if (profiles.size() != 1) return null;
        FitProfileRow profile = profiles.getFirst();
        if (!"EU".equals(profile.sizeSystem())
                || !Set.of("RUNS_SMALL", "TRUE_TO_SIZE", "RUNS_LARGE").contains(profile.fitTendency())
                || !Set.of("NARROW", "REGULAR", "WIDE").contains(profile.widthProfile())) return null;

        Set<String> visibleSizes = variants.stream().map(VariantView::size).collect(java.util.stream.Collectors.toSet());
        if (visibleSizes.isEmpty()) return null;
        List<FitRangeView> ranges = jdbc.query("""
                SELECT size_ranges.size_label, size_ranges.min_foot_length_mm,
                       size_ranges.max_foot_length_mm, size_ranges.min_foot_width_mm,
                       size_ranges.max_foot_width_mm
                FROM catalog_shoe_fit_size_range size_ranges
                WHERE size_ranges.profile_id = ?
                ORDER BY
                    CASE WHEN TRY_CONVERT(DECIMAL(10,2), size_ranges.size_label) IS NULL THEN 1 ELSE 0 END,
                    TRY_CONVERT(DECIMAL(10,2), size_ranges.size_label),
                    size_ranges.size_label
                """, (rs, row) -> new FitRangeView(rs.getString("size_label"),
                        rs.getBigDecimal("min_foot_length_mm"), rs.getBigDecimal("max_foot_length_mm"),
                        rs.getBigDecimal("min_foot_width_mm"), rs.getBigDecimal("max_foot_width_mm")), profile.id())
                .stream().filter(range -> visibleSizes.contains(range.size())).toList();
        if (ranges.size() != visibleSizes.size()
                || !ranges.stream().map(FitRangeView::size).collect(java.util.stream.Collectors.toSet()).equals(visibleSizes)) {
            return null;
        }
        return new FitGuidance(profile.sizeSystem(), profile.fitTendency(), profile.widthProfile(),
                fitAssistantSupported, ranges);
    }

    private static String trimmed(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static ProductPresentation presentation(String vi, String en) {
        return vi == null || en == null ? null : new ProductPresentation(new LocalizedSummary(vi, en));
    }

    private static ProductEvidence evidence(String intendedUse, String primarySurface, String upperConstruction,
            String cutProfile, String primarySoleProfile) {
        ProductEvidence evidence = new ProductEvidence(enumValue(ProductEvidence.IntendedUse.class, intendedUse),
                enumValue(ProductEvidence.PrimarySurface.class, primarySurface),
                enumValue(ProductEvidence.UpperConstruction.class, upperConstruction),
                enumValue(ProductEvidence.CutProfile.class, cutProfile),
                enumValue(ProductEvidence.PrimarySoleProfile.class, primarySoleProfile));
        return evidence.isEmpty() ? null : evidence;
    }

    private static FitSummary fitSummary(String tendency, String width) {
        return tendency == null || width == null ? null : new FitSummary(tendency, width);
    }

    private static <E extends Enum<E>> E enumValue(Class<E> type, String value) {
        return value == null ? null : Enum.valueOf(type, value);
    }

    private static LocalDateTime utc(Instant instant) {
        return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
    }
}
