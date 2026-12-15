package io.quarkus.benchmarks.site;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.jboss.logging.Logger;
import org.yaml.snakeyaml.Yaml;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

/**
 * Writes data/charts.json: every chart alias, and the charts it serves.
 * <p>
 * The site reads it when it is built, so this has to run first: Maven runs it after compiling (see pom.xml). Its benchmarks.* settings come from config/application.properties, and can be
 * overridden by system properties and environment variables (see {@link ChartsConfig}).
 */
public final class ChartCataloger {

    private static final Logger LOG = Logger.getLogger(ChartCataloger.class);

    // The graphics generator names a run's charts after its metrics.json
    private static final String RUN_CHART_PREFIX = "metrics-";
    private static final List<String> FORMATS = List.of("svg", "png");
    private final ChartsConfig config;
    private final Path base;
    private final Path dataDir;

    /**
     * @param base    the site directory, which relative paths in the config are resolved against
     * @param dataDir the data directory, which holds releases.yaml
     */
    ChartCataloger(ChartsConfig config, Path base, Path dataDir) {
        this.config = config;
        this.base = base;
        this.dataDir = dataDir;
    }

    /**
     * @param args the site directory; the file to write, relative to it (its directory must hold releases.yaml); then any
     *             settings as key=value, which take precedence over the config (the tests use their own runs this way)
     */
    public static void main(String[] args) throws IOException {
        Path base = Path.of(args.length > 0 ? args[0] : ".").toAbsolutePath().normalize();
        Path output = base.resolve(args.length > 1 ? args[1] : "data/charts.json");
        Map<String, String> overrides = new LinkedHashMap<>();
        for (int i = 2; i < args.length; i++) {
            int equals = args[i].indexOf('=');
            if (equals < 1) {
                throw new IllegalArgumentException("Expected key=value, but got '" + args[i] + "'");
            }
            overrides.put(args[i].substring(0, equals), args[i].substring(equals + 1));
        }
        List<AliasCharts> entries = new ChartCataloger(ChartsConfig.load(base, overrides), base, output.getParent()).catalogue();
        Files.createDirectories(output.getParent());
        new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT).writeValue(output.toFile(), entries);
        LOG.infof("Wrote %d chart aliases to %s", entries.size(), output);
    }

    List<AliasCharts> catalogue() {
        if (!config.aliases().enabled()) {
            LOG.info("Chart aliases are turned off");
            return List.of();
        }
        Path resultsDir = base.resolve(config.resultsDir()).normalize();
        Path imagesDir = base.resolve(config.imagesDir()).normalize();
        Set<String> excluded = Set.copyOf(config.exclude());
        List<Run> all = new RunCatalogue().find(resultsDir, imagesDir, config.defaultScenario());
        if (all.isEmpty()) {
            LOG.warnf("No runs with charts in %s and %s, so there are no chart aliases", resultsDir, imagesDir);
        }
        Set<String> known = all.stream().map(Run::key).collect(Collectors.toSet());
        excluded.stream().filter(e -> !known.contains(e))
                .forEach(e -> LOG.warnf("benchmarks.exclude names %s, which is not a run with charts", e));
        List<Run> runs = all.stream().filter(r -> !excluded.contains(r.key())).filter(this::hasRequiredCharts).toList();

        List<Releases.Release> releases = releases();
        ChartAliases.Settings settings = new ChartAliases.Settings(config.aliases().fallback(),
                config.aliases().minVersion().map(MinorVersion::of));
        List<ChartAliases.Alias> aliases = ChartAliases.resolve(runs, releases, settings);

        List<AliasCharts> entries = new ArrayList<>();
        for (ChartAliases.Alias alias : aliases) {
            LOG.infof("Chart alias %s is run %s (Quarkus %s)", alias.directory(), alias.run().id(), alias.run().version());
            entries.add(entry(alias));
        }
        return entries;
    }

    /**
     * Whether a run has every required chart. A run's charts directory can exist when generation skipped charts for missing
     * data, and such a run must not win latest. This looks at the run's own files, not at the catalogue built from them.
     */
    private boolean hasRequiredCharts(Run run) {
        if (config.requiredCharts().isEmpty()) {
            return true;
        }
        Set<String> names = files(run.charts()).stream().map(f -> aliasName(f, run.scenario())).collect(Collectors.toSet());
        List<String> missing = config.requiredCharts().stream().filter(c -> !names.contains(c)).toList();
        if (!missing.isEmpty()) {
            LOG.warnf("Leaving out %s, as it lacks the required charts %s", run.key(), missing);
        }
        return missing.isEmpty();
    }

    private List<Releases.Release> releases() {
        Path file = dataDir.resolve("releases.yaml");
        if (!Files.isRegularFile(file)) {
            throw new IllegalStateException("No Quarkus releases in " + file + ", so there would be no latest-lts and no fallback."
                    + " It is synced from quarkus.io.");
        }
        try (InputStream in = Files.newInputStream(file)) {
            Object yaml = new Yaml().load(in);
            return new ObjectMapper().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                    .convertValue(yaml, Releases.class).releases();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private AliasCharts entry(ChartAliases.Alias alias) {
        Run run = alias.run();
        String link = alias.directory() + "/";

        List<AliasCharts.Copy> copies = new ArrayList<>();
        for (String file : files(run.charts())) {
            String name = aliasName(file, alias.scenario());
            String source = run.charts().resolve(file).toAbsolutePath().toString();
            copies.add(new AliasCharts.Copy("/" + link + name, source));
            if (config.aliases().legacyUrls() && alias.name().equals(ChartAliases.LATEST)) {
                legacyPaths(alias, name).forEach(legacy -> copies.add(new AliasCharts.Copy(legacy, source)));
            }
        }

        return new AliasCharts(link, copies);
    }

    /**
     * metrics-tuned-composite-for-main-comparison-dark.svg becomes composite-for-main-comparison-dark.svg.
     * Runs from before scenarios were recorded have no scenario in their chart names.
     */
    static String aliasName(String runChart, String scenario) {
        String name = runChart.startsWith(RUN_CHART_PREFIX) ? runChart.substring(RUN_CHART_PREFIX.length()) : runChart;
        return name.startsWith(scenario + "-") ? name.substring(scenario.length() + 1) : name;
    }

    /**
     * The URLs the data sync's latest copies used to be served at, which are linked from outside
     */
    static List<String> legacyPaths(ChartAliases.Alias alias, String name) {
        String benchmark = alias.benchmark();
        String scenario = alias.scenario();
        return List.of(
                "/%s/%s-latest-%s-%s".formatted(scenario, benchmark, scenario, name),
                "/%s/%s/results-latest-%s-%s".formatted(benchmark, scenario, scenario, name));
    }

    private static List<String> files(Path dir) {
        try (Stream<Path> files = Files.list(dir)) {
            return files.filter(Files::isRegularFile)
                    .map(f -> f.getFileName().toString())
                    .filter(f -> FORMATS.stream().anyMatch(format -> f.endsWith("." + format)))
                    .sorted()
                    .toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
