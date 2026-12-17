package io.quarkus.infra.performance.graphics;

import static io.quarkus.infra.performance.graphics.PngAssertions.PALETTE;
import static io.quarkus.infra.performance.graphics.PngAssertions.RGBA;
import static io.quarkus.infra.performance.graphics.PngAssertions.assertSamePixels;
import static io.quarkus.infra.performance.graphics.PngAssertions.colourType;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;

import org.apache.batik.transcoder.TranscoderException;
import org.apache.batik.transcoder.TranscoderInput;
import org.apache.batik.transcoder.TranscoderOutput;
import org.apache.batik.transcoder.image.PNGTranscoder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Checks that exported PNGs have exactly the pixels Batik's own PNG writer would have produced. */
class PngExporterTest {

    // Flat colours with no anti-aliasing, so exactly three colours on any machine: a palette
    private static final String FLAT_SVG = """
            <svg xmlns="http://www.w3.org/2000/svg" width="300" height="120" shape-rendering="crispEdges">
              <rect width="300" height="120" fill="#fafafa"/>
              <rect x="10" y="20" width="200" height="30" fill="#4695eb"/>
              <circle cx="250" cy="70" r="30" fill="#ff004a"/>
            </svg>
            """;

    // How many colours anti-aliased text produces depends on the fonts installed, so whether this fits in a palette
    // varies between machines
    private static final String TEXT_SVG = """
            <svg xmlns="http://www.w3.org/2000/svg" width="300" height="60">
              <rect width="300" height="60" fill="#fafafa"/>
              <text x="10" y="40" font-family="sans-serif" font-size="20">Quarkus 42 ms</text>
            </svg>
            """;

    // A gradient through several colours has too many for a palette, and the background is transparent
    private static final String GRADIENT_SVG = """
            <svg xmlns="http://www.w3.org/2000/svg" width="400" height="100">
              <defs><linearGradient id="g">
                <stop offset="0" stop-color="#000"/><stop offset="0.33" stop-color="#f00"/>
                <stop offset="0.66" stop-color="#0f0"/><stop offset="1" stop-color="#00f"/>
              </linearGradient></defs>
              <rect x="10" y="10" width="380" height="80" fill="url(#g)" opacity="0.7"/>
            </svg>
            """;

    @TempDir
    Path dir;

    @Test
    void flatShapesAreSmallerWithIdenticalPixels() throws Exception {
        byte[] ours = export(FLAT_SVG);
        byte[] batik = renderWithBatik(FLAT_SVG);

        assertEquals(PALETTE, colourType(ours));
        assertSamePixels(batik, ours);
        assertTrue(ours.length < batik.length, "expected fewer than Batik's " + batik.length + " bytes, got " + ours.length);
    }

    @Test
    void textHasIdenticalPixels() throws Exception {
        assertSamePixels(renderWithBatik(TEXT_SVG), export(TEXT_SVG));
    }

    @Test
    void translucentGradientHasIdenticalPixels() throws Exception {
        byte[] ours = export(GRADIENT_SVG);
        byte[] batik = renderWithBatik(GRADIENT_SVG);

        assertEquals(RGBA, colourType(ours));
        assertSamePixels(batik, ours);
    }

    private byte[] export(String svg) throws IOException {
        Path svgFile = dir.resolve("chart.svg");
        Files.writeString(svgFile, svg);
        new PngExporter().exportAsPng(svgFile);
        return Files.readAllBytes(dir.resolve("chart.png"));
    }

    private static byte[] renderWithBatik(String svg) throws TranscoderException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        new PNGTranscoder().transcode(new TranscoderInput(new StringReader(svg)), new TranscoderOutput(out));
        return out.toByteArray();
    }
}
