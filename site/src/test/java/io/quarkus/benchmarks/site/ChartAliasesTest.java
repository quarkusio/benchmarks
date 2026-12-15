package io.quarkus.benchmarks.site;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

import org.junit.jupiter.api.Test;

class ChartAliasesTest {

    private static final ChartAliases.Settings FALLBACK = new ChartAliases.Settings(true, Optional.empty());
    private static final ChartAliases.Settings NO_FALLBACK = new ChartAliases.Settings(false, Optional.empty());

    private static final List<Releases.Release> RELEASES = List.of(
            release("4.0", false, true),
            release("3.40", true, false),
            release("3.39", false, false),
            release("3.38", false, false),
            release("3.33", true, false),
            release("3.32", false, false));

    @Test
    void latestIsTheNewestRunOnTheNewestReleasedMinor() {
        var aliases = resolve(List.of(run("a", "3.38.1", "2026-08-01T00:00:00Z"), run("b", "3.40.1", "2026-10-01T00:00:00Z"),
                run("c", "3.40.1.1", "2026-11-01T00:00:00Z"), run("d", "3.39.5", "2026-12-01T00:00:00Z")), FALLBACK);
        assertEquals("c", aliases.get("latest"));
    }

    @Test
    void latestIgnoresUpcomingMinors() {
        var aliases = resolve(List.of(run("a", "3.40.1", "2026-10-01T00:00:00Z"), run("b", "4.0.0.CR1", "2026-11-11T00:00:00Z")),
                FALLBACK);
        assertEquals("a", aliases.get("latest"));
        assertEquals("b", aliases.get("4.0"), "an upcoming minor still gets its own alias once it has a run");
    }

    @Test
    void aMinorTheReleaseListDoesNotKnowCountsAsReleased() {
        var aliases = resolve(List.of(run("a", "3.40.1", "2026-10-01T00:00:00Z"), run("b", "3.41.0", "2026-11-11T00:00:00Z")),
                FALLBACK);
        assertEquals("b", aliases.get("latest"));
        assertEquals("b", aliases.get("3.41"));
    }

    @Test
    void latestLtsIsTheNewestLtsWithARun() {
        var aliases = resolve(List.of(run("a", "3.33.2", "2026-04-01T00:00:00Z"), run("b", "3.39.5", "2026-09-01T00:00:00Z")),
                FALLBACK);
        assertEquals("a", aliases.get("latest-lts"), "3.40 has no run, and 3.39 is not an LTS");
    }

    @Test
    void fallbackGoesToTheNewestRunOnAnOlderMinor() {
        var aliases = resolve(List.of(run("a", "3.32.4", "2026-03-01T00:00:00Z"), run("b", "3.38.1", "2026-08-01T00:00:00Z")),
                FALLBACK);
        assertEquals("a", aliases.get("3.33"));
        assertEquals("b", aliases.get("3.38"));
        assertEquals("b", aliases.get("3.39"));
        assertEquals("b", aliases.get("3.40"));
        assertEquals(null, aliases.get("4.0"), "an upcoming minor does not fall back");
    }

    @Test
    void thereIsNothingToFallBackToBeforeTheOldestRun() {
        var aliases = resolve(List.of(run("a", "3.38.1", "2026-08-01T00:00:00Z")), FALLBACK);
        assertEquals(null, aliases.get("3.33"));
        assertEquals(null, aliases.get("3.32"));
    }

    @Test
    void withoutFallbackOnlyMinorsWithARunGetAnAlias() {
        var aliases = resolve(List.of(run("a", "3.32.4", "2026-03-01T00:00:00Z"), run("b", "3.38.1", "2026-08-01T00:00:00Z")),
                NO_FALLBACK);
        assertEquals(Map.of("latest", "b", "3.32", "a", "3.38", "b"), aliases);
    }

    @Test
    void minVersionLeavesOutOlderMinorsButNotLatestOrLatestLts() {
        var aliases = resolve(List.of(run("a", "3.33.2", "2026-04-01T00:00:00Z"), run("b", "3.38.1", "2026-08-01T00:00:00Z")),
                new ChartAliases.Settings(true, Optional.of(MinorVersion.of("3.39"))));
        assertEquals(Map.of("latest", "b", "latest-lts", "a", "3.39", "b", "3.40", "b"), aliases);
    }

    @Test
    void scenariosAreResolvedSeparately() {
        var tuned = run("t", "3.40.1", "2026-10-01T00:00:00Z");
        var ootb = new Run("bench", "o", "ootb", "3.32.4", Instant.parse("2026-03-01T00:00:00Z"), Path.of("o"));
        var aliases = ChartAliases.resolve(List.of(tuned, ootb), RELEASES, NO_FALLBACK);
        assertEquals(List.of("bench/ootb/latest", "bench/ootb/3.32", "bench/tuned/latest", "bench/tuned/latest-lts",
                "bench/tuned/3.40"), aliases.stream().map(ChartAliases.Alias::directory).toList());
    }

    @Test
    void minorVersions() {
        assertEquals(new MinorVersion(3, 40), MinorVersion.of("3.40.1.1"));
        assertEquals(new MinorVersion(4, 0), MinorVersion.of("4.0.0.CR1"));
        assertEquals(new MinorVersion(3, 9), MinorVersion.of("3.9"));
        assertEquals(-1, Integer.signum(MinorVersion.of("3.9").compareTo(MinorVersion.of("3.10"))));
        assertThrows(IllegalArgumentException.class, () -> MinorVersion.of("999-SNAPSHOT"));
    }

    @Test
    void runTimesInBothNamingSchemes() {
        assertEquals(Optional.of(Instant.parse("2025-11-05T19:28:55Z")), RunCatalogue.parseTime("2025-11-05_19-28-55"));
        assertEquals(Optional.of(Instant.parse("2026-06-02T22:38:06Z")), RunCatalogue.parseTime("2026-06-02T22:38:06Z"));
        assertEquals(Optional.empty(), RunCatalogue.parseTime("tuned"));
    }

    @Test
    void chartNames() {
        assertEquals("composite-for-main-comparison-dark.svg",
                ChartCataloger.aliasName("metrics-tuned-composite-for-main-comparison-dark.svg", "tuned"));
        assertEquals("build-duration-for-all-dark.png", ChartCataloger.aliasName("metrics-build-duration-for-all-dark.png", "tuned"));
        var alias = new ChartAliases.Alias("spring-quarkus-perf-comparison", "tuned", "latest", null);
        assertEquals(List.of(
                "/tuned/spring-quarkus-perf-comparison-latest-tuned-composite-for-all-dark.svg",
                "/spring-quarkus-perf-comparison/tuned/results-latest-tuned-composite-for-all-dark.svg"),
                ChartCataloger.legacyPaths(alias, "composite-for-all-dark.svg"));
    }

    @Test
    void chartsAreGroupedWithTheMainComparisonFirst() {
        var groups = ChartCataloger.groups(new java.util.TreeSet<>(List.of("throughput-for-all", "composite-for-all",
                "throughput-for-main-comparison", "new-metric-for-all")));
        assertEquals(List.of("main-comparison", "all"), groups.stream().map(AliasPage.Group::id).toList());
        assertEquals(List.of("composite", "throughput", "new-metric"),
                groups.get(1).charts().stream().map(AliasPage.Chart::metric).toList());
        assertEquals("New metric", groups.get(1).charts().get(2).title());
        assertEquals(Optional.of("throughput-for-all"), ChartCataloger.chartName("throughput-for-all-dark.png"));
        assertEquals(Optional.empty(), ChartCataloger.chartName("metrics.json"));
    }

    private static Map<String, String> resolve(List<Run> runs, ChartAliases.Settings settings) {
        Map<String, String> byName = new TreeMap<>();
        ChartAliases.resolve(runs, RELEASES, settings).forEach(a -> byName.put(a.name(), a.run().id()));
        return byName;
    }

    private static Run run(String id, String version, String time) {
        return new Run("bench", id, "tuned", version, Instant.parse(time), Path.of(id));
    }

    private static Releases.Release release(String version, boolean lts, boolean upcoming) {
        return new Releases.Release(version, lts, upcoming);
    }
}
