package io.quarkus.infra.performance.graphics;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.awt.image.IndexColorModel;
import java.io.IOException;
import java.io.OutputStream;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageTypeSpecifier;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.metadata.IIOMetadataNode;
import javax.imageio.stream.ImageOutputStream;

/**
 * Writes an image as the smallest PNG we can make without changing any pixel. Charts are flat colours plus
 * anti-aliasing, so most have no more than 256 distinct colours and can be stored as a palette, at one byte per pixel
 * instead of four. Images with more colours are stored as RGB, and the alpha channel is only kept if some pixel
 * actually uses it.
 */
public final class PngEncoder {

    private static final int MAX_PALETTE_SIZE = 256;
    private static final int PALETTE_BITS = 8;
    private static final int OPAQUE = 0xFF;
    // For PNG, quality 0 means the strongest compression
    private static final float MAX_COMPRESSION = 0f;

    private static final String PNG_METADATA_FORMAT = "javax_imageio_png_1.0";
    /** The same as Batik wrote. Without it, some apps (such as Keynote) assume 72 DPI, and show the chart larger. */
    private static final int DOTS_PER_INCH = 96;
    private static final double METRES_PER_INCH = 0.0254;
    // PNG records resolution per metre, not per inch
    static final int PIXELS_PER_METRE = (int) Math.round(DOTS_PER_INCH / METRES_PER_INCH);

    private PngEncoder() {
    }

    public static void write(BufferedImage image, OutputStream out) throws IOException {
        BufferedImage reduced = reduce(image);
        ImageWriter writer = ImageIO.getImageWritersByFormatName("png").next();
        try (ImageOutputStream ios = ImageIO.createImageOutputStream(out)) {
            ImageWriteParam param = writer.getDefaultWriteParam();
            param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            param.setCompressionQuality(MAX_COMPRESSION);
            writer.setOutput(ios);
            writer.write(null, new IIOImage(reduced, null, metadata(writer, reduced, param)), param);
        } finally {
            writer.dispose();
        }
    }

    /** Metadata recording the resolution, so the image is shown at the intended size. */
    private static IIOMetadata metadata(ImageWriter writer, BufferedImage image, ImageWriteParam param)
            throws IOException {
        IIOMetadata metadata = writer.getDefaultImageMetadata(ImageTypeSpecifier.createFromRenderedImage(image), param);
        IIOMetadataNode physicalSize = new IIOMetadataNode("pHYs");
        physicalSize.setAttribute("pixelsPerUnitXAxis", String.valueOf(PIXELS_PER_METRE));
        physicalSize.setAttribute("pixelsPerUnitYAxis", String.valueOf(PIXELS_PER_METRE));
        physicalSize.setAttribute("unitSpecifier", "meter");
        IIOMetadataNode root = new IIOMetadataNode(PNG_METADATA_FORMAT);
        root.appendChild(physicalSize);
        metadata.mergeTree(PNG_METADATA_FORMAT, root);
        return metadata;
    }

    /** Converts the image to the most compact lossless representation: a palette if possible, otherwise RGB or ARGB. */
    private static BufferedImage reduce(BufferedImage image) {
        int width = image.getWidth();
        int height = image.getHeight();
        int[] argb = image.getRGB(0, 0, width, height, null, 0, width);
        boolean opaque = Arrays.stream(argb).allMatch(pixel -> new Color(pixel, true).getAlpha() == OPAQUE);

        Optional<Map<Integer, Integer>> palette = palette(argb);
        if (palette.isPresent()) {
            return toIndexed(argb, width, height, palette.get(), opaque);
        }
        BufferedImage reduced = new BufferedImage(width, height,
                opaque ? BufferedImage.TYPE_INT_RGB : BufferedImage.TYPE_INT_ARGB);
        reduced.setRGB(0, 0, width, height, argb, 0, width);
        return reduced;
    }

    /** Maps each distinct colour to its palette index, or is empty if there are too many colours for a palette. */
    private static Optional<Map<Integer, Integer>> palette(int[] argb) {
        Map<Integer, Integer> palette = new HashMap<>();
        for (int pixel : argb) {
            palette.putIfAbsent(pixel, palette.size());
            if (palette.size() > MAX_PALETTE_SIZE) {
                return Optional.empty();
            }
        }
        return Optional.of(palette);
    }

    private static BufferedImage toIndexed(int[] argb, int width, int height, Map<Integer, Integer> palette,
            boolean opaque) {
        int size = palette.size();
        byte[] r = new byte[size];
        byte[] g = new byte[size];
        byte[] b = new byte[size];
        byte[] a = new byte[size];
        palette.forEach((pixel, index) -> {
            Color colour = new Color(pixel, true);
            r[index] = (byte) colour.getRed();
            g[index] = (byte) colour.getGreen();
            b[index] = (byte) colour.getBlue();
            a[index] = (byte) colour.getAlpha();
        });

        // Without an alpha array there's no tRNS chunk, which is what we want for opaque images
        IndexColorModel colourModel = opaque
                ? new IndexColorModel(PALETTE_BITS, size, r, g, b)
                : new IndexColorModel(PALETTE_BITS, size, r, g, b, a);
        BufferedImage indexed = new BufferedImage(width, height, BufferedImage.TYPE_BYTE_INDEXED, colourModel);

        int[] indices = Arrays.stream(argb).map(palette::get).toArray();
        indexed.getRaster().setPixels(0, 0, width, height, indices);
        return indexed;
    }
}
