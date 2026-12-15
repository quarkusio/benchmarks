package io.quarkus.infra.performance.graphics.charts.fonts;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

import org.apache.fontbox.ttf.CmapLookup;
import org.apache.fontbox.ttf.TTFParser;
import org.apache.fontbox.ttf.TrueTypeFont;
import org.apache.pdfbox.io.RandomAccessReadBuffer;
import org.junit.jupiter.api.Test;

class FontSubsetterTest {

    private static final String TEXT = "Quarkus 3 vs Spring (ms) ×";
    // A CJK character and an emoji, neither of which is in Open Sans; the emoji is also outside the BMP
    private static final int NOT_IN_FONT = 0x4E2D;
    private static final int OUTSIDE_BMP = 0x1F600;

    private final byte[] ttf = EmbeddableFont.OPENSANS.getTtf(FontStyle.PLAIN);

    @Test
    void woffContainerIsWellFormed() throws IOException {
        byte[] woff = FontSubsetter.subsetAsWoff(ttf, codePoints(TEXT)).woff();
        ByteBuffer in = ByteBuffer.wrap(woff);

        assertEquals(0x774F4646, in.getInt(0), "signature should be 'wOFF'");
        assertEquals(0x00010000, in.getInt(4), "flavor should be TrueType");
        assertEquals(woff.length, in.getInt(8), "header length should match the actual length");
        int numTables = in.getShort(12) & 0xFFFF;
        assertEquals(0, in.getShort(14), "reserved should be zero");

        List<String> tags = new ArrayList<>();
        int expectedSfntSize = 12 + numTables * 16;
        int previousEnd = 44 + numTables * 20;
        for (int i = 0; i < numTables; i++) {
            int entry = 44 + i * 20;
            tags.add(tag(in.getInt(entry)));
            int offset = in.getInt(entry + 4);
            int compLength = in.getInt(entry + 8);
            int origLength = in.getInt(entry + 12);
            assertEquals(0, offset % 4, "tables should be 4-byte aligned");
            assertTrue(offset >= previousEnd, "tables should not overlap");
            assertTrue(compLength <= origLength, "stored data should never be bigger than the original");
            previousEnd = offset + compLength;
            expectedSfntSize += (origLength + 3) & ~3;
        }
        assertEquals(expectedSfntSize, in.getInt(16), "totalSfntSize should be the size of the decoded font");
        assertEquals(tags.stream().sorted().toList(), tags, "table directory should be sorted by tag");
    }

    @Test
    void keepsOnlyGlyphRenderingTables() throws IOException {
        try (TrueTypeFont font = decode(FontSubsetter.subsetAsWoff(ttf, codePoints(TEXT)).woff())) {
            Set<String> tables = font.getTableMap().keySet();
            assertTrue(tables.containsAll(Set.of("cmap", "glyf", "head", "hmtx", "loca")), tables::toString);
            for (String dropped : List.of("GSUB", "GPOS", "GDEF", "DSIG")) {
                assertFalse(tables.contains(dropped), dropped + " should have been dropped");
            }
        }
    }

    @Test
    void subsetHasGlyphsForRequestedCharactersOnly() throws IOException {
        try (TrueTypeFont original = parse(ttf);
             TrueTypeFont subset = decode(FontSubsetter.subsetAsWoff(ttf, codePoints(TEXT)).woff())) {
            CmapLookup cmap = subset.getUnicodeCmapLookup();
            for (int codePoint : codePoints(TEXT)) {
                assertNotEquals(0, cmap.getGlyphId(codePoint), "missing glyph for " + Character.toString(codePoint));
            }
            assertEquals(0, cmap.getGlyphId('Z'), "unrequested characters should not be in the subset");
            assertTrue(subset.getNumberOfGlyphs() < original.getNumberOfGlyphs() / 10,
                    "subset should be much smaller than the original");
        }
    }

    @Test
    void reportsOnlyCodePointsTheFontCovers() throws IOException {
        Set<Integer> requested = codePoints(TEXT);
        requested.add(NOT_IN_FONT);
        requested.add(OUTSIDE_BMP);

        Set<Integer> covered = FontSubsetter.subsetAsWoff(ttf, requested).codePoints();

        assertEquals(codePoints(TEXT), covered);
    }

    @Test
    void cssOnlyClaimsCoveredCodePoints() {
        Set<Integer> requested = codePoints("Ab");
        requested.add(NOT_IN_FONT);
        requested.add(OUTSIDE_BMP);

        String css = EmbeddableFont.OPENSANS.getCss(requested);

        assertTrue(css.contains("unicode-range: U+20, U+41, U+62;"), css);
        assertFalse(css.contains("U+4E2D"), "should not claim a character the font lacks");
        assertFalse(css.contains("U+1F600"), "should not claim a character outside the BMP");
    }

    private static Set<Integer> codePoints(String text) {
        return text.codePoints().boxed().collect(Collectors.toCollection(TreeSet::new));
    }

    private static String tag(int tag) {
        return new String(ByteBuffer.allocate(4).putInt(tag).array(), java.nio.charset.StandardCharsets.ISO_8859_1);
    }

    private static TrueTypeFont parse(byte[] sfnt) throws IOException {
        return new TTFParser().parse(new RandomAccessReadBuffer(sfnt));
    }

    /** A minimal WOFF 1.0 decoder, so the result can be read back with FontBox. */
    private static TrueTypeFont decode(byte[] woff) throws IOException {
        ByteBuffer in = ByteBuffer.wrap(woff);
        int numTables = in.getShort(12) & 0xFFFF;
        ByteBuffer out = ByteBuffer.allocate(in.getInt(16));
        out.putInt(in.getInt(4)).putShort((short) numTables).putShort((short) 0).putShort((short) 0).putShort((short) 0);

        int dataOffset = 12 + numTables * 16;
        for (int i = 0; i < numTables; i++) {
            int entry = 44 + i * 20;
            int offset = in.getInt(entry + 4);
            int compLength = in.getInt(entry + 8);
            int origLength = in.getInt(entry + 12);
            byte[] stored = new byte[compLength];
            in.get(offset, stored);
            byte[] table = compLength < origLength ? inflate(stored, origLength) : stored;

            out.putInt(12 + i * 16, in.getInt(entry));
            out.putInt(12 + i * 16 + 4, in.getInt(entry + 16));
            out.putInt(12 + i * 16 + 8, dataOffset);
            out.putInt(12 + i * 16 + 12, origLength);
            out.put(dataOffset, table);
            dataOffset += (origLength + 3) & ~3;
        }
        return parse(out.array());
    }

    private static byte[] inflate(byte[] data, int length) throws IOException {
        Inflater inflater = new Inflater();
        try {
            inflater.setInput(data);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            while (!inflater.finished()) {
                out.write(buffer, 0, inflater.inflate(buffer));
            }
            assertEquals(length, out.size(), "inflated table should be its original length");
            return out.toByteArray();
        } catch (DataFormatException e) {
            throw new IOException(e);
        } finally {
            inflater.end();
        }
    }
}
