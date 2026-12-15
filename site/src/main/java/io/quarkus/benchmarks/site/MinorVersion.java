package io.quarkus.benchmarks.site;

import java.util.Comparator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A Quarkus minor stream, such as 3.40. Runs record a full version (3.40.1.1, 4.0.0.CR1), and are grouped by this.
 */
public record MinorVersion(int major, int minor) implements Comparable<MinorVersion> {

    private static final Pattern LEADING_MINOR = Pattern.compile("^(\\d+)\\.(\\d+)(?:[.\\-].*)?$");
    private static final Comparator<MinorVersion> ORDER = Comparator.comparingInt(MinorVersion::major)
            .thenComparingInt(MinorVersion::minor);

    /**
     * @throws IllegalArgumentException if the version does not start with major.minor
     */
    public static MinorVersion of(String version) {
        Matcher matcher = LEADING_MINOR.matcher(version == null ? "" : version.trim());
        if (!matcher.matches()) {
            throw new IllegalArgumentException("Not a Quarkus version: '" + version + "'");
        }
        return new MinorVersion(Integer.parseInt(matcher.group(1)), Integer.parseInt(matcher.group(2)));
    }

    @Override
    public int compareTo(MinorVersion other) {
        return ORDER.compare(this, other);
    }

    @Override
    public String toString() {
        return major + "." + minor;
    }
}
