package io.quarkus.infra.performance.graphics;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;

import javax.imageio.ImageIO;

/** Helpers for checking how a PNG was encoded, and that it decodes to the expected pixels. */
final class PngAssertions {

    // PNG colour types, from the IHDR chunk
    static final int RGB = 2;
    static final int PALETTE = 3;
    static final int RGBA = 6;

    // The 8-byte signature, then the IHDR chunk's length (4), type (4), width (4), height (4) and bit depth (1)
    private static final int IHDR_COLOUR_TYPE_OFFSET = 25;

    private PngAssertions() {
    }

    static int colourType(byte[] png) {
        return png[IHDR_COLOUR_TYPE_OFFSET];
    }

    static void assertSamePixels(byte[] expected, byte[] actual) throws IOException {
        assertSamePixels(decode(expected), actual);
    }

    static void assertSamePixels(BufferedImage expected, byte[] actual) throws IOException {
        BufferedImage decoded = decode(actual);
        int width = expected.getWidth();
        int height = expected.getHeight();
        assertEquals(width, decoded.getWidth());
        assertEquals(height, decoded.getHeight());
        assertArrayEquals(expected.getRGB(0, 0, width, height, null, 0, width),
                decoded.getRGB(0, 0, width, height, null, 0, width));
    }

    private static BufferedImage decode(byte[] png) throws IOException {
        return ImageIO.read(new ByteArrayInputStream(png));
    }
}
