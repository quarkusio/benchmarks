package io.quarkus.benchmarks.site;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;

/**
 * The benchmarks.* settings of ChartCataloger, with the defaults documented here. A setting comes from, in order: the
 * arguments, system properties, environment variables (benchmarks.aliases.min-version is BENCHMARKS_ALIASES_MIN_VERSION),
 * then config/application.properties, where a setting prefixed with the profile, such as %test.benchmarks.exclude, takes precedence over the plain one
 * when benchmarks.profile is set (as an argument or system property). The tests use the test profile.
 *
 * @param resultsDir   the perf lab results: one directory per benchmark, holding one directory per run with its metrics.json
 * @param imagesDir    the generated charts, laid out like the results
 * @param defaultScenario the scenario of runs that predate scenarios being recorded. They ran the main branch, which is tuned.
 * @param exclude      runs the aliases skip, as benchmark/run, such as spring-quarkus-perf-comparison/2026-11-03T19:19:26Z.
 *                     Use it to take a bad run out of latest; its own charts stay where they are.
 * @param requiredCharts the charts, by their alias names (such as throughput-for-main-comparison-light.svg), that a run must have
 *                     to be served. A run whose generation skipped charts, because data was missing, is left out, so it cannot
 *                     become latest. Without any, runs are not checked.
 * @param aliases      the settings of the aliases themselves
 */
public record ChartsConfig(Path resultsDir, Path imagesDir, String defaultScenario, List<String> exclude, List<String> requiredCharts, Aliases aliases) {

    /**
     * @param enabled    whether the site serves the chart aliases at all. Pull request previews turn them off, as they hold
     *                   copies of the charts and the previews leave the charts out.
     * @param fallback   whether a released minor with no run of its own takes the newest run on an older minor
     * @param minVersion the oldest minor that gets an alias of its own, such as 3.33. Every alias is a full copy of a run's
     *                   charts, as GitHub Pages cannot redirect, so this bounds the size of the site.
     * @param legacyUrls whether the charts are also served at the URLs the data sync used to create, such as
     *                   tuned/spring-quarkus-perf-comparison-latest-tuned-*.svg and
     *                   spring-quarkus-perf-comparison/tuned/results-latest-tuned-*.svg
     */
    public record Aliases(boolean enabled, boolean fallback, Optional<String> minVersion, boolean legacyUrls) {
    }

    /**
     * @param base      the site directory, which holds config/application.properties
     * @param arguments settings that take precedence over everything else (the tests use their own runs this way)
     */
    static ChartsConfig load(Path base, Map<String, String> arguments) throws IOException {
        Properties file = new Properties();
        Path properties = base.resolve("config/application.properties");
        if (Files.isRegularFile(properties)) {
            try (InputStream in = Files.newInputStream(properties)) {
                file.load(in);
            }
        }
        String profile = arguments.getOrDefault("benchmarks.profile", System.getProperty("benchmarks.profile", ""));
        Lookup lookup = new Lookup(arguments, file, profile);
        return new ChartsConfig(
                Path.of(lookup.get("benchmarks.results-dir", "../results")),
                Path.of(lookup.get("benchmarks.images-dir", "../images")),
                lookup.get("benchmarks.default-scenario", "tuned"),
                Arrays.stream(lookup.get("benchmarks.exclude", "").split(",")).map(String::trim)
                        .filter(s -> !s.isEmpty()).toList(),
                Arrays.stream(lookup.get("benchmarks.required-charts", "").split(",")).map(String::trim)
                        .filter(s -> !s.isEmpty()).toList(),
                new Aliases(
                        Boolean.parseBoolean(lookup.get("benchmarks.aliases.enabled", "true")),
                        Boolean.parseBoolean(lookup.get("benchmarks.aliases.fallback", "true")),
                        Optional.ofNullable(lookup.get("benchmarks.aliases.min-version", "")).filter(v -> !v.isBlank()),
                        Boolean.parseBoolean(lookup.get("benchmarks.aliases.legacy-urls", "true"))));
    }

    private record Lookup(Map<String, String> arguments, Properties file, String profile) {

        String get(String key, String defaultValue) {
            String value = arguments.get(key);
            if (value == null) {
                value = System.getProperty(key);
            }
            if (value == null) {
                value = System.getenv(key.toUpperCase().replaceAll("[.-]", "_"));
            }
            if (value == null && !profile.isBlank()) {
                value = file.getProperty("%" + profile + "." + key);
            }
            if (value == null) {
                value = file.getProperty(key);
            }
            return value == null ? defaultValue : value.trim();
        }
    }
}
