package io.quarkus.infra.performance.graphics;

import static io.quarkus.infra.performance.graphics.PngAssertions.PALETTE;
import static io.quarkus.infra.performance.graphics.PngAssertions.RGB;
import static io.quarkus.infra.performance.graphics.PngAssertions.RGBA;
import static io.quarkus.infra.performance.graphics.PngAssertions.assertSamePixels;
import static io.quarkus.infra.performance.graphics.PngAssertions.colourType;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.function.IntBinaryOperator;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;

import org.junit.jupiter.api.Test;
import org.w3c.dom.Element;

class PngEncoderTest {

    private static final int OPAQUE_WHITE = 0xFFFFFFFF;
    private static final int OPAQUE_BLACK = 0xFF000000;
    private static final int TRANSPARENT = 0x00000000;
    private static final int HALF_TRANSPARENT_RED = 0x80FF0000;

    @Test
    void fewColoursAreStoredAsAPalette() throws IOException {
        BufferedImage checkerboard = image(16, 16, (x, y) -> (x + y) % 2 == 0 ? OPAQUE_WHITE : OPAQUE_BLACK);

        byte[] png = encode(checkerboard);

        assertEquals(PALETTE, colourType(png));
        assertSamePixels(checkerboard, png);
    }

    @Test
    void translucentPaletteKeepsAlpha() throws IOException {
        BufferedImage stripes = image(10, 10, (x, y) -> x % 2 == 0 ? TRANSPARENT : HALF_TRANSPARENT_RED);

        byte[] png = encode(stripes);

        assertEquals(PALETTE, colourType(png));
        assertSamePixels(stripes, png);
    }

    @Test
    void opaqueImageWithTooManyColoursForAPaletteDropsAlpha() throws IOException {
        // Every pixel a different colour: 4096 of them
        BufferedImage image = image(64, 64, (x, y) -> OPAQUE_BLACK | (y * 64 + x));

        byte[] png = encode(image);

        assertEquals(RGB, colourType(png));
        assertSamePixels(image, png);
    }

    @Test
    void translucentImageWithTooManyColoursForAPaletteKeepsAlpha() throws IOException {
        BufferedImage image = image(64, 64, (x, y) -> HALF_TRANSPARENT_RED | (y * 64 + x));

        byte[] png = encode(image);

        assertEquals(RGBA, colourType(png));
        assertSamePixels(image, png);
    }

    @Test
    void recordsTheResolution() throws IOException {
        byte[] png = encode(image(1, 1, (x, y) -> OPAQUE_WHITE));

        Element physicalSize = metadataNode(png, "pHYs");

        assertEquals(String.valueOf(PngEncoder.PIXELS_PER_METRE), physicalSize.getAttribute("pixelsPerUnitXAxis"));
        assertEquals(String.valueOf(PngEncoder.PIXELS_PER_METRE), physicalSize.getAttribute("pixelsPerUnitYAxis"));
        assertEquals("meter", physicalSize.getAttribute("unitSpecifier"));
    }

    @Test
    void tagsPaletteImagesAsSrgb() throws IOException {
        byte[] png = encode(image(2, 2, (x, y) -> x == 0 ? OPAQUE_WHITE : OPAQUE_BLACK));

        assertEquals(PALETTE, colourType(png));
        assertEquals(PngEncoder.SRGB_RENDERING_INTENT, metadataNode(png, "sRGB").getAttribute("renderingIntent"));
    }

    @Test
    void tagsRgbImagesAsSrgb() throws IOException {
        byte[] png = encode(image(64, 64, (x, y) -> OPAQUE_BLACK | (y * 64 + x)));

        assertEquals(RGB, colourType(png));
        assertEquals(PngEncoder.SRGB_RENDERING_INTENT, metadataNode(png, "sRGB").getAttribute("renderingIntent"));
    }

    private static BufferedImage image(int width, int height, IntBinaryOperator colourAt) {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                image.setRGB(x, y, colourAt.applyAsInt(x, y));
            }
        }
        return image;
    }

    private static byte[] encode(BufferedImage image) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        PngEncoder.write(image, out);
        return out.toByteArray();
    }

    private static Element metadataNode(byte[] png, String name) throws IOException {
        ImageReader reader = ImageIO.getImageReadersByFormatName("png").next();
        try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(png))) {
            reader.setInput(in);
            String format = reader.getImageMetadata(0).getNativeMetadataFormatName();
            Element root = (Element) reader.getImageMetadata(0).getAsTree(format);
            return (Element) root.getElementsByTagName(name).item(0);
        } finally {
            reader.dispose();
        }
    }
}
