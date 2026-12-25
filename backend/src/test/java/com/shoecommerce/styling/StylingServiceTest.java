package com.shoecommerce.styling;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;

import com.shoecommerce.catalog.ProductEvidence;
import com.shoecommerce.catalog.StorefrontCatalogService;
import com.shoecommerce.catalog.StorefrontCatalogService.FitSummary;
import com.shoecommerce.catalog.StorefrontCatalogService.PriceSummary;
import com.shoecommerce.catalog.StorefrontCatalogService.ProductDetail;
import com.shoecommerce.catalog.StorefrontCatalogService.StylingCandidate;
import com.shoecommerce.platform.api.InvalidRequestException;
import com.shoecommerce.styling.StylingAssistant.CompatibilityLevel;
import com.shoecommerce.styling.StylingAssistant.RawStylingAdvice;
import com.shoecommerce.styling.StylingAssistant.StylingPrompt;

class StylingServiceTest {
    @Test
    void rejectsNonImageOrOversizedUploadsBeforeReadingCatalog() throws IOException {
        var catalog = mock(StorefrontCatalogService.class);
        var assistant = mock(StylingAssistant.class);
        when(assistant.isAvailable()).thenReturn(true);
        StylingService service = new StylingService(catalog, assistant);
        UUID id = UUID.randomUUID();

        assertThatThrownBy(() -> service.checkOutfit(id, Locale.ENGLISH, MediaType.IMAGE_PNG, "plain-text".getBytes()))
                .isInstanceOf(InvalidRequestException.class);
        assertThatThrownBy(() -> service.checkOutfit(id, Locale.ENGLISH, MediaType.IMAGE_JPEG, png(40, 40)))
                .isInstanceOf(InvalidRequestException.class);
        assertThatThrownBy(() -> service.checkOutfit(id, Locale.ENGLISH, MediaType.IMAGE_PNG, png(2049, 5)))
                .isInstanceOf(InvalidRequestException.class);
        assertThatThrownBy(() -> service.checkOutfit(id, Locale.ENGLISH, MediaType.IMAGE_PNG,
                new byte[StylingImage.MAX_BYTES + 1])).isInstanceOf(InvalidRequestException.class);
        verifyNoInteractions(catalog);
    }

    @Test
    void filtersAiAlternativeIdsAgainstLiveAvailableCatalogProductsOnly() throws IOException {
        UUID currentId = UUID.randomUUID();
        UUID validAltId = UUID.randomUUID();
        UUID outOfStockId = UUID.randomUUID();
        UUID hallucinatedId = UUID.randomUUID();

        StorefrontCatalogService catalog = mock(StorefrontCatalogService.class);
        StylingAssistant assistant = mock(StylingAssistant.class);

        when(catalog.detail(currentId)).thenReturn(new ProductDetail(
                currentId, "Court High", "Court", "Court Originals", true, false, true, 1,
                "/products/court-high.png", "/products/court-high.png", true, List.of(), List.of(),
                new PriceSummary("SINGLE", 1690000, 1690000, "VND"), List.of(), null, null,
                new ProductEvidence(
                        ProductEvidence.IntendedUse.CASUAL_DAILY,
                        ProductEvidence.PrimarySurface.SMOOTH_HARD_SURFACE,
                        ProductEvidence.UpperConstruction.SYNTHETIC_LEATHER,
                        ProductEvidence.CutProfile.HIGH_TOP,
                        ProductEvidence.PrimarySoleProfile.CUPSOLE),
                new FitSummary("TRUE_TO_SIZE", "REGULAR")));
        when(catalog.stylingCandidates(currentId)).thenReturn(List.of(
                new StylingCandidate(validAltId, "Court Classic", "Court", 1490000,
                        "/products/court-classic.png")));
        when(assistant.isAvailable()).thenReturn(true);
        when(assistant.evaluateOutfit(any())).thenReturn(new RawStylingAdvice(
                "Quần tây xám đậm",
                CompatibilityLevel.MEDIUM,
                List.of("Giày cổ cao hơi kén ống quần tây ôm."),
                "Có thể cân nhắc mẫu cổ thấp gọn hơn.",
                List.of(hallucinatedId, outOfStockId, validAltId)));

        StylingService service = new StylingService(catalog, assistant);
        byte[] original = png(900, 450);
        var result = service.checkOutfit(currentId, Locale.forLanguageTag("vi-VN"), MediaType.IMAGE_PNG, original);

        assertThat(result.status()).isEqualTo("ANALYZED");
        assertThat(result.compatibilityLevel()).isEqualTo(CompatibilityLevel.MEDIUM);
        assertThat(result.alternatives()).extracting(StylingService.SuggestedProduct::id)
                .containsExactly(validAltId);
        assertThat(result.alternatives().getFirst().fromAmount()).isEqualTo(1490000L);
        var prompt = ArgumentCaptor.forClass(StylingPrompt.class);
        verify(assistant).evaluateOutfit(prompt.capture());
        assertThat(prompt.getValue().candidates()).extracting(StylingAssistant.CatalogCandidate::id)
                .containsExactly(validAltId);
        byte[] cleanJpeg = prompt.getValue().imageBytes();
        assertThat(cleanJpeg).startsWith((byte) 0xFF, (byte) 0xD8).isNotEqualTo(original);
        var resized = ImageIO.read(new ByteArrayInputStream(cleanJpeg));
        assertThat(resized.getWidth()).isEqualTo(768);
        assertThat(resized.getHeight()).isEqualTo(384);
    }

    @Test
    void returnsCleanUnavailableStateWhenProviderIsNotConfigured() throws IOException {
        UUID currentId = UUID.randomUUID();
        StorefrontCatalogService catalog = mock(StorefrontCatalogService.class);
        StylingAssistant assistant = mock(StylingAssistant.class);

        when(catalog.detail(currentId)).thenReturn(new ProductDetail(
                currentId, "Court High", "Court", "Court Originals", true, false, true, 1,
                "/products/court-high.png", "/products/court-high.png", true, List.of(), List.of(),
                new PriceSummary("SINGLE", 1690000, 1690000, "VND"), List.of(), null, null, null, null));
        when(assistant.isAvailable()).thenReturn(false);

        StylingService service = new StylingService(catalog, assistant);
        var result = service.checkOutfit(currentId, Locale.ENGLISH, MediaType.IMAGE_PNG, png(40, 40));

        assertThat(result.status()).isEqualTo("UNAVAILABLE");
        assertThat(result.unavailableReason()).isEqualTo("NOT_CONFIGURED");
        assertThatThrownBy(() -> service.checkOutfit(currentId, Locale.ENGLISH, MediaType.IMAGE_JPEG, "not JPEG".getBytes()))
                .isInstanceOf(InvalidRequestException.class);
    }

    static byte[] png(int width, int height) throws IOException {
        var bytes = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB), "PNG", bytes);
        return bytes.toByteArray();
    }

}
