package io.quarkus.infra.performance.graphics.charts.fonts;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.zip.Deflater;

import org.apache.fontbox.ttf.CmapLookup;
import org.apache.fontbox.ttf.TTFParser;
import org.apache.fontbox.ttf.TTFSubsetter;
import org.apache.fontbox.ttf.TrueTypeFont;
import org.apache.pdfbox.io.RandomAccessReadBuffer;

/**
 * Reduces a TrueType font to the glyphs for a set of code points, and packages the result as WOFF 1.0 (zlib-compressed
 * sfnt) so it can be embedded in an SVG as a data URI. There's no pure-Java WOFF2 (brotli) encoder, but WOFF1 of a
 * subset font is only a few KB, and is supported by every browser that supports WOFF2.
 */
final class FontSubsetter {

    private static final int WOFF_SIGNATURE = 0x774F4646; // 'wOFF'
    private static final int WOFF_HEADER_SIZE = 44;
    private static final int WOFF_DIRECTORY_ENTRY_SIZE = 20;

    /**
     * Only the tables needed to render glyphs are kept. Without an explicit list, FontBox copies every table in the
     * font, including GSUB/GPOS/GDEF (which refer to the original glyph IDs, so are wrong after subsetting) and DSIG
     * (whose signature no longer matches). Some renderers, notably iOS, then pick the wrong glyphs.
     */
    private static final List<String> KEPT_TABLES = List.of("OS/2", "cmap", "cvt ", "fpgm", "gasp", "glyf", "head",
            "hhea", "hmtx", "loca", "maxp", "name", "post", "prep");

    private FontSubsetter() {
    }

    /**
     * A subset font, and the code points it actually has glyphs for. Those can be fewer than were asked for, because
     * the original font may not cover them all.
     */
    record Subset(byte[] woff, Set<Integer> codePoints) {
    }

    static Subset subsetAsWoff(byte[] ttf, Set<Integer> requested) throws IOException {
        try (TrueTypeFont font = new TTFParser().parse(new RandomAccessReadBuffer(ttf))) {
            Set<Integer> covered = coveredCodePoints(font, requested);
            return new Subset(toWoff(subsetAsTtf(font, covered)), covered);
        }
    }

    /**
     * The requested code points that the font has a glyph for. Code points outside the Basic Multilingual Plane are
     * left out even if the font has them, because FontBox only writes a format 4 cmap, which can't map them.
     */
    private static Set<Integer> coveredCodePoints(TrueTypeFont font, Set<Integer> requested) throws IOException {
        CmapLookup cmap = font.getUnicodeCmapLookup();
        Set<Integer> covered = new TreeSet<>();
        for (int codePoint : requested) {
            if (codePoint <= 0xFFFF && cmap.getGlyphId(codePoint) != 0) {
                covered.add(codePoint);
            }
        }
        return Collections.unmodifiableSet(covered);
    }

    private static byte[] subsetAsTtf(TrueTypeFont font, Set<Integer> codePoints) throws IOException {
        TTFSubsetter subsetter = new TTFSubsetter(font, KEPT_TABLES);
        subsetter.addAll(codePoints);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        subsetter.writeToStream(out);
        return out.toByteArray();
    }

    /** Wraps an sfnt (TrueType) font in a WOFF 1.0 container, compressing each table with zlib. */
    static byte[] toWoff(byte[] sfnt) throws IOException {
        ByteBuffer in = ByteBuffer.wrap(sfnt);
        int flavor = in.getInt(0);
        int numTables = in.getShort(4) & 0xFFFF;

        record Table(int tag, int checksum, byte[] original, byte[] stored) {
        }

        // WOFF requires the table directory to be sorted by tag
        TreeMap<Long, Table> tables = new TreeMap<>();
        for (int i = 0; i < numTables; i++) {
            int entry = 12 + i * 16;
            int tag = in.getInt(entry);
            int checksum = in.getInt(entry + 4);
            int offset = in.getInt(entry + 8);
            int length = in.getInt(entry + 12);
            byte[] original = new byte[length];
            in.get(offset, original);
            byte[] compressed = deflate(original);
            // Per the spec, only store compressed if it's actually smaller
            byte[] stored = compressed.length < original.length ? compressed : original;
            tables.put(tag & 0xFFFFFFFFL, new Table(tag, checksum, original, stored));
        }

        List<Table> sorted = new ArrayList<>(tables.values());
        int offset = WOFF_HEADER_SIZE + numTables * WOFF_DIRECTORY_ENTRY_SIZE;
        int totalSfntSize = 12 + numTables * 16;
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        ByteArrayOutputStream directory = new ByteArrayOutputStream();
        DataOutputStream dir = new DataOutputStream(directory);
        for (Table t : sorted) {
            dir.writeInt(t.tag());
            dir.writeInt(offset + body.size());
            dir.writeInt(t.stored().length);
            dir.writeInt(t.original().length);
            dir.writeInt(t.checksum());
            body.write(t.stored());
            pad4(body);
            totalSfntSize += (t.original().length + 3) & ~3;
        }

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        DataOutputStream header = new DataOutputStream(out);
        header.writeInt(WOFF_SIGNATURE);
        header.writeInt(flavor);
        header.writeInt(offset + body.size()); // total WOFF length
        header.writeShort(numTables);
        header.writeShort(0); // reserved
        header.writeInt(totalSfntSize);
        header.writeShort(1); // major version
        header.writeShort(0); // minor version
        header.writeInt(0); // metaOffset
        header.writeInt(0); // metaLength
        header.writeInt(0); // metaOrigLength
        header.writeInt(0); // privOffset
        header.writeInt(0); // privLength
        out.write(directory.toByteArray());
        out.write(body.toByteArray());
        return out.toByteArray();
    }

    private static byte[] deflate(byte[] data) {
        Deflater deflater = new Deflater(Deflater.BEST_COMPRESSION);
        try {
            deflater.setInput(data);
            deflater.finish();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            while (!deflater.finished()) {
                out.write(buffer, 0, deflater.deflate(buffer));
            }
            return out.toByteArray();
        } finally {
            deflater.end();
        }
    }

    private static void pad4(ByteArrayOutputStream out) {
        while (out.size() % 4 != 0) {
            out.write(0);
        }
    }
}
