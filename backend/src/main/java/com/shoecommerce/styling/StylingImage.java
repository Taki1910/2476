package com.shoecommerce.styling;

import java.awt.Color;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;

import org.springframework.http.MediaType;

import com.shoecommerce.platform.api.InvalidRequestException;

final class StylingImage {
    static final int MAX_BYTES = 2 * 1024 * 1024;
    private static final int MAX_SIDE = 2048;
    private static final int MAX_PROVIDER_SIDE = 768;

    private StylingImage() { }

    static void checkSize(byte[] bytes) {
        if (bytes == null || bytes.length == 0 || bytes.length > MAX_BYTES) throw invalid();
    }

    static byte[] toJpeg(MediaType type, byte[] bytes) {
        String format;
        if (MediaType.IMAGE_JPEG.equalsTypeAndSubtype(type)) format = "JPEG";
        else if (MediaType.IMAGE_PNG.equalsTypeAndSubtype(type)) format = "PNG";
        else throw invalid();
        try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) throw invalid();
            var reader = readers.next();
            try {
                if (!format.equalsIgnoreCase(reader.getFormatName())) throw invalid();
                reader.setInput(input, true, true);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width < 1 || height < 1 || width > MAX_SIDE || height > MAX_SIDE) throw invalid();
                reader.addIIOReadWarningListener((source, warning) -> { throw invalid(); });
                return resizeAndEncode(reader.read(0));
            } finally {
                reader.dispose();
            }
        } catch (IOException | RuntimeException exception) {
            throw invalid();
        }
    }

    private static byte[] resizeAndEncode(BufferedImage image) throws IOException {
        double scale = Math.min(1d, (double) MAX_PROVIDER_SIDE / Math.max(image.getWidth(), image.getHeight()));
        int width = Math.max(1, (int) Math.round(image.getWidth() * scale));
        int height = Math.max(1, (int) Math.round(image.getHeight() * scale));
        var clean = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        var graphics = clean.createGraphics();
        try {
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            graphics.drawImage(image, 0, 0, width, height, Color.WHITE, null);
        } finally {
            graphics.dispose();
        }
        var bytes = new ByteArrayOutputStream();
        try (var output = new MemoryCacheImageOutputStream(bytes)) {
            if (!ImageIO.write(clean, "JPEG", output)) throw invalid();
        }
        byte[] result = bytes.toByteArray();
        checkSize(result);
        return result;
    }

    static InvalidRequestException invalid() {
        return new InvalidRequestException("STYLING_IMAGE_INVALID", "Choose a valid PNG or JPEG image up to 2 MB and 2048 pixels per side.");
    }
}
