package com.shoecommerce.styling;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;

import com.shoecommerce.catalog.StorefrontCatalogService;
import com.shoecommerce.styling.StylingAssistant.CatalogCandidate;
import com.shoecommerce.styling.StylingAssistant.CompatibilityLevel;
import com.shoecommerce.styling.StylingAssistant.RawStylingAdvice;
import com.shoecommerce.styling.StylingAssistant.StylingPrompt;
import com.shoecommerce.styling.StylingAssistant.StylingProviderException;

@Service
public class StylingService {
    private static final Logger LOG = LoggerFactory.getLogger(StylingService.class);
    private static final Semaphore STYLING_SLOTS = new Semaphore(2, true);

    private final StorefrontCatalogService catalog;
    private final StylingAssistant assistant;

    public StylingService(StorefrontCatalogService catalog, StylingAssistant assistant) {
        this.catalog = catalog;
        this.assistant = assistant;
    }

    boolean isAvailable() { return assistant.isAvailable(); }

    public StylingResult checkOutfit(UUID productId, Locale locale, MediaType contentType, byte[] imageBytes) {
        long started = System.nanoTime();
        StylingImage.checkSize(imageBytes);
        if (!STYLING_SLOTS.tryAcquire()) {
            LOG.info("styling outcome=BUSY total_ms={}", millisSince(started));
            return StylingResult.unavailable("BUSY");
        }

        long imageMillis = -1;
        long catalogMillis = -1;
        long providerStarted = 0;
        long providerMillis = -1;
        String outcome = "FAILED";
        try {
            byte[] normalizedImage = StylingImage.toJpeg(contentType, imageBytes);
            imageMillis = millisSince(started);
            if (!isAvailable()) {
                outcome = "NOT_CONFIGURED";
                return StylingResult.unavailable("NOT_CONFIGURED");
            }
            long catalogStarted = System.nanoTime();
            StorefrontCatalogService.ProductDetail product = catalog.detail(productId);
            var sellableProducts = catalog.stylingCandidates(productId);
            Map<UUID, StorefrontCatalogService.StylingCandidate> candidateMap = sellableProducts.stream()
                    .collect(Collectors.toMap(StorefrontCatalogService.StylingCandidate::id, Function.identity()));
            List<CatalogCandidate> candidates = sellableProducts.stream()
                    .map(item -> new CatalogCandidate(item.id(), item.name(), item.category()))
                    .toList();

            catalogMillis = millisSince(catalogStarted);
            providerStarted = System.nanoTime();
            RawStylingAdvice advice = assistant.evaluateOutfit(new StylingPrompt(
                    product.name(),
                    product.category(),
                    product.collection(),
                    product.evidence(),
                    "en".equals(locale.getLanguage()) ? "en" : "vi",
                    normalizedImage,
                    candidates));
            providerMillis = millisSince(providerStarted);

            List<SuggestedProduct> alternatives = advice.suggestedAlternativeIds().stream()
                    .distinct()
                    .map(candidateMap::get)
                    .filter(java.util.Objects::nonNull)
                    .limit(2)
                    .map(item -> new SuggestedProduct(item.id(), item.name(), item.category(), item.fromAmount(), item.image()))
                    .toList();

            outcome = "ANALYZED";
            return new StylingResult("ANALYZED", null, advice.outfitObserved(), advice.compatibilityLevel(),
                    advice.reasons(), advice.stylingAdvice(), alternatives);
        } catch (StylingProviderException providerFailure) {
            outcome = providerFailure.category().name();
            return StylingResult.unavailable(outcome);
        } finally {
            STYLING_SLOTS.release();
            if (providerStarted != 0 && providerMillis < 0) providerMillis = millisSince(providerStarted);
            LOG.info("styling outcome={} image_ms={} catalog_ms={} provider_ms={} total_ms={}",
                    outcome, imageMillis, catalogMillis, providerMillis, millisSince(started));
        }
    }

    private static long millisSince(long started) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
    }

    public record SuggestedProduct(UUID id, String name, String category, long fromAmount, String image) { }

    public record StylingResult(
            String status,
            String unavailableReason,
            String outfitObserved,
            CompatibilityLevel compatibilityLevel,
            List<String> reasons,
            String stylingAdvice,
            List<SuggestedProduct> alternatives) {
        static StylingResult unavailable(String reason) {
            return new StylingResult("UNAVAILABLE", reason, null, null, List.of(), null, List.of());
        }
    }
}
