package com.shoecommerce.styling;

import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.shoecommerce.platform.api.InvalidRequestException;

@RestController
@RequestMapping("/api/v1/storefront/products")
public final class StylingController {
    private static final Logger LOG = LoggerFactory.getLogger(StylingController.class);
    private final StylingService service;

    public StylingController(StylingService service) {
        this.service = service;
    }

    @GetMapping("/styling-availability")
    ResponseEntity<Availability> availability() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new Availability(service.isAvailable()));
    }

    record Availability(boolean available) { }

    @PostMapping(value = "/{productId}/styling-check",
            consumes = { MediaType.IMAGE_JPEG_VALUE, MediaType.IMAGE_PNG_VALUE })
    StylingService.StylingResult checkOutfit(
            @PathVariable UUID productId,
            HttpServletRequest request) {
        if (request.getQueryString() != null) {
            throw new InvalidRequestException("STYLING_IMAGE_ONLY", "Send one image without query parameters.");
        }
        try {
            long uploadStarted = System.nanoTime();
            var bytes = request.getInputStream().readNBytes(StylingImage.MAX_BYTES + 1);
            LOG.info("styling body_read_ms={}", TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - uploadStarted));
            StylingImage.checkSize(bytes);
            var type = MediaType.parseMediaType(request.getContentType());
            return service.checkOutfit(productId, request.getLocale(), type, bytes);
        } catch (IOException exception) {
            throw StylingImage.invalid();
        }
    }
}
