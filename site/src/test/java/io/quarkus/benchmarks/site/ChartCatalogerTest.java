package io.quarkus.benchmarks.site;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ChartCatalogerTest {

    private static final String BENCHMARK = "bench";
    private static final String RELEASES = "releases:\n  - version: \"3.40\"\n    lts: true\n";

    @TempDir
    Path dir;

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
    void theBuildFailsWithoutTheReleaseList() {
        var e = assertThrows(IllegalStateException.class, () -> catalogue(List.of()));
        assertTrue(e.getMessage().contains("releases.yaml"), e.getMessage());
    }

    @Test
    void aRunLackingARequiredChartIsLeftOut() throws IOException {
        Files.writeString(dir.resolve("releases.yaml"), RELEASES);
        run("2026-10-01T00:00:00Z", "3.40.1", "throughput-light.svg", "composite-dark.svg");
        run("2026-11-01T00:00:00Z", "3.40.2", "throughput-light.svg");

        var entries = catalogue(List.of("throughput-light.svg", "composite-dark.svg"));
        assertFalse(entries.isEmpty());
        assertTrue(entries.stream().flatMap(a -> a.copies().stream()).allMatch(c -> c.from().contains("2026-10-01")),
                "the newer run lacks a required chart, so only the complete run is served");

        var unchecked = catalogue(List.of());
        assertTrue(unchecked.stream().flatMap(a -> a.copies().stream()).anyMatch(c -> c.from().contains("2026-11-01")),
                "without required charts, the newest run is served");
    }

    private List<AliasCharts> catalogue(List<String> required) {
        var config = new ChartsConfig(Path.of("results"), Path.of("images"), "tuned", List.of(), required,
                new ChartsConfig.Aliases(true, true, Optional.empty(), true));
        return new ChartCataloger(config, dir, dir).catalogue();
    }

    private void run(String id, String version, String... charts) throws IOException {
        Path results = Files.createDirectories(dir.resolve("results").resolve(BENCHMARK).resolve(id));
        Files.writeString(results.resolve("metrics.json"),
                "{\"config\":{\"quarkus\":{\"version\":\"" + version + "\"},\"repo\":{\"scenario\":\"tuned\"}}}");
        Path images = Files.createDirectories(dir.resolve("images").resolve(BENCHMARK).resolve(id));
        for (String chart : charts) {
            Files.writeString(images.resolve("metrics-tuned-" + chart), "<svg/>");
        }
    }
}
