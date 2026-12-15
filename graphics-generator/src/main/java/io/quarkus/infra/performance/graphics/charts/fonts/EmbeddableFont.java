package io.quarkus.infra.performance.graphics.charts.fonts;

import java.awt.Font;
import java.awt.FontFormatException;
import java.awt.GraphicsEnvironment;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

import static io.quarkus.infra.performance.graphics.charts.fonts.FontStyle.BOLD;
import static io.quarkus.infra.performance.graphics.charts.fonts.FontStyle.ITALIC;
import static io.quarkus.infra.performance.graphics.charts.fonts.FontStyle.PLAIN;

public class EmbeddableFont {

    //             Java GraphicsEnvironment needs a ttf font, not a woff, so read from the github repo
    // AWT has poor support for variable fonts. For width calculations other than bold and plain, we need to use the named variant of the fonts
    // (Even with the richer weights in TextAttributes, the graphics engine will fall back to the standard widths)

    public static final EmbeddableFont OPENSANS = new EmbeddableFont("Open Sans", List.of("Arial", "Noto Sans", "sans-serif"),
            Map.of(
                PLAIN, new FontUrls("https://github.com/googlefonts/opensans/raw/refs/heads/main/fonts/ttf/OpenSans-Light.ttf"),
                BOLD, new FontUrls("https://github.com/googlefonts/opensans/raw/refs/heads/main/fonts/ttf/OpenSans-SemiBold.ttf"),
                ITALIC, new FontUrls("https://github.com/googlefonts/opensans/raw/refs/heads/main/fonts/ttf/OpenSans-LightItalic.ttf")
            ));
    private final String familyDeclaration;
    private final String fontName;
    private final Map<FontStyle, Font> fonts;

    private record FontUrls(String ttf) {
    }

    private record DownloadedFont(Font font, byte[] raw, FontStyle style) {
    }

    private final List<DownloadedFont> downloadedFonts;
    // Subsetting is deterministic, and many charts use the same characters, so remember the results
    private final Map<String, String> cssCache = new ConcurrentHashMap<>();

    private EmbeddableFont(String fontName, List<String> fallbacks, Map<FontStyle, FontUrls> fontUrls) {

        this.fontName = fontName;

        downloadedFonts = fontUrls.entrySet().stream().map(entry -> loadAndRegisterFont(entry.getValue(), entry.getKey()))
                .sorted((a, b) -> a.font.getFontName().compareTo(b.font.getFontName()))
                .collect(Collectors.toList());

        fonts = downloadedFonts.stream().collect(Collectors.toMap(d -> d.style, DownloadedFont::font));

        familyDeclaration = "'" + fontName + " Light', '" + fontName + "', " + fallbacks.stream().map(s -> "'" + s + "'").collect(Collectors.joining(", ")).replaceAll("'sans-serif'", "sans-serif");

    }

    private DownloadedFont loadAndRegisterFont(FontUrls fontUrls, FontStyle style) {
        try {
            // Download the TTF font file for Java
            byte[] ttfBytes = downloadFont(fontUrls.ttf());

            Font font;
            try (InputStream stream = new ByteArrayInputStream(ttfBytes)) {
                font = Font.createFont(Font.TRUETYPE_FONT, stream);
                if (style == ITALIC) {
                    // Just for italics, we also need to add the metadata saying the font is italic; if we do it for bold, width calculations are based on an artificially fat width and everything is misaligned
                    font = font.deriveFont(Font.ITALIC);
                }
            }

            // To make fonts work, we need a css declaration (below), and we also need to tell Java about the font (done here)
            GraphicsEnvironment
                    .getLocalGraphicsEnvironment()
                    .registerFont(font);


            return new DownloadedFont(font, ttfBytes, style);
        } catch (URISyntaxException | IOException | FontFormatException e) {
            throw new RuntimeException("Failed to load font from " + fontUrls.ttf(), e);
        }
    }


    public String[] getNames() {
        return fonts.values().stream().map(Font::getName).toList().toArray(new String[0]);
    }

    /**
     * Gets a font instance with the specified style and size. This should be used instead of new Font(), partly for better control of styles,
     * but also because on Linux, there's a metrics difference between fonts created using new Font() and fonts created with deriveFont().
     * That can cause wonky spacing on CI-generated images.
     */
    public Font getFont(FontStyle style, float size) {
        // If the style doesn't exist, fall back to the first font we find
        return fonts.get(style).deriveFont(size);
    }

    /**
     * Generates the @font-face CSS for this font, with each face subset to only the given characters.
     * Embedding the complete fonts makes up most of the size of a chart.
     */
    public String getCss(Set<Integer> codePoints) {
        // Always include the space, so that it doesn't matter whether the caller remembered it
        Set<Integer> required = new TreeSet<>(codePoints);
        required.add((int) ' ');
        String key = required.toString();
        return cssCache.computeIfAbsent(key, k -> downloadedFonts.stream()
                .map(f -> generateFontFaceCSS(f, required))
                .collect(Collectors.joining(" ")));
    }

    public String getName() {
        return fontName;
    }

    /** The original TrueType bytes of one face, for tests. */
    byte[] getTtf(FontStyle style) {
        return downloadedFonts.stream().filter(f -> f.style == style).findFirst().orElseThrow().raw();
    }

    private static byte[] downloadFont(String fontUrl) throws URISyntaxException, IOException {
        // Determine cache directory inside build folder
        Path cacheDir = Paths.get("target", "fonts");
        Files.createDirectories(cacheDir);

        // Derive a safe file name from the URL
        String fileName = Paths.get(new URI(fontUrl).getPath()).getFileName().toString();
        Path cachedFont = cacheDir.resolve(fileName);

        // If cached font exists, load from disk
        if (Files.exists(cachedFont)) {
            return Files.readAllBytes(cachedFont);
        }

        // Otherwise download and cache it
        byte[] data;
        try (InputStream in = new URI(fontUrl).toURL().openStream()) {
            data = in.readAllBytes();
        }

        // Save to cache
        Files.write(cachedFont, data, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);

        return data;
    }

    private static String generateFontFaceCSS(DownloadedFont downloadedFont, Set<Integer> codePoints) {
        // To try out the fallback visually, just mangle what goes into the url: line

        FontSubsetter.Subset subset;
        try {
            subset = FontSubsetter.subsetAsWoff(downloadedFont.raw(), codePoints);
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to subset font " + downloadedFont.font().getFontName(), e);
        }
        if (subset.codePoints().isEmpty()) {
            // An empty unicode-range is invalid, and would be ignored, so the face would claim every character
            return "";
        }
        String base64Font = Base64.getEncoder().encodeToString(subset.woff());
        String fontName = downloadedFont.font().getFontName();
        // Only claim the characters that are actually in the subset, so anything else falls through to the next font
        String unicodeRange = subset.codePoints().stream().map(cp -> "U+" + Integer.toHexString(cp).toUpperCase()).collect(Collectors.joining(", "));
        return """
                  @font-face {
                    font-family: '%s';
                    src:
                      url('data:font/woff;base64,%s') format('woff'),
                      local(%s),
                      local(%s);
                    unicode-range: %s;
                    font-style: normal;
                  }
                """.formatted(fontName, base64Font, fontName, fontName.replaceAll(" ", ""), unicodeRange);
    }

    public String getFamilyDeclaration() {
        return familyDeclaration;
    }


}
