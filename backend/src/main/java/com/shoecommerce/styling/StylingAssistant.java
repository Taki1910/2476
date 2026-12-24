package com.shoecommerce.styling;

import java.util.List;
import java.util.UUID;

import com.shoecommerce.catalog.ProductEvidence;

public interface StylingAssistant {
    boolean isAvailable();

    RawStylingAdvice evaluateOutfit(StylingPrompt prompt);

    enum CompatibilityLevel {
        HIGH, MEDIUM, LOW
    }

    enum UnavailableCategory {
        DISABLED, NOT_CONFIGURED, TIMEOUT, PROVIDER_ERROR
    }

    record CatalogCandidate(UUID id, String name, String category) { }

    record StylingPrompt(
            String productName,
            String category,
            String collection,
            ProductEvidence evidence,
            String locale,
            byte[] imageBytes,
            List<CatalogCandidate> candidates) { }

    record RawStylingAdvice(
            String outfitObserved,
            CompatibilityLevel compatibilityLevel,
            List<String> reasons,
            String stylingAdvice,
            List<UUID> suggestedAlternativeIds) { }

    final class StylingProviderException extends RuntimeException {
        private final UnavailableCategory category;

        public StylingProviderException(UnavailableCategory category, String message) {
            super(message);
            this.category = category;
        }

        public UnavailableCategory category() {
            return category;
        }
    }
}
