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
 * Writes data/charts.json: every chart alias, with the run it shows and the charts it serves.
 * <p>
 * Roq reads data when the site is built, and the charts collection makes a page of each alias, so this has to run first:
 * Maven runs it after compiling (see pom.xml). Its benchmarks.* settings come from config/application.properties, and can be
 * overridden by system properties and environment variables (see {@link ChartsConfig}).
 */
public final class ChartCataloger {

    private static final Logger LOG = Logger.getLogger(ChartCataloger.class);

    // The graphics generator names a run's charts after its metrics.json
    private static final String RUN_CHART_PREFIX = "metrics-";
    private static final List<String> THEMES = List.of("light", "dark");
    private static final List<String> FORMATS = List.of("svg", "png");
    private static final String MAIN_GROUP = "main-comparison";
    // The order charts appear in on a page, the composite first as it is the summary
    private static final Map<String, String> METRICS = new LinkedHashMap<>();
    static {
        METRICS.put("composite", "Summary");
        METRICS.put("throughput", "Throughput");
        METRICS.put("boot-and-first-response-time", "Boot and first response time");
        METRICS.put("memory-rss", "Memory (RSS)");
        METRICS.put("build-duration", "Build duration");
        METRICS.put("density-by-rss", "Deployment density");
        METRICS.put("load-density", "Load density");
    }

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
        List<AliasPage> entries = new ChartCataloger(ChartsConfig.load(base, overrides), base, output.getParent()).catalogue();
        Files.createDirectories(output.getParent());
        new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT).writeValue(output.toFile(), entries);
        LOG.infof("Wrote %d chart aliases to %s", entries.size(), output);
    }

    List<AliasPage> catalogue() {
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
        List<Run> runs = all.stream().filter(r -> !excluded.contains(r.key())).toList();

        List<Releases.Release> releases = releases();
        ChartAliases.Settings settings = new ChartAliases.Settings(config.aliases().fallback(),
                config.aliases().minVersion().map(MinorVersion::of));
        List<ChartAliases.Alias> aliases = ChartAliases.resolve(runs, releases, settings);

        List<AliasPage> entries = new ArrayList<>();
        for (ChartAliases.Alias alias : aliases) {
            LOG.infof("Chart alias %s is run %s (Quarkus %s)", alias.directory(), alias.run().id(), alias.run().version());
            entries.add(entry(alias, aliases));
        }
        return entries;
    }

    private List<Releases.Release> releases() {
        Path file = dataDir.resolve("releases.yaml");
        if (!Files.isRegularFile(file)) {
            LOG.warnf("No Quarkus releases in %s, so there is no latest-lts and no fallback", file);
            return List.of();
        }
        try (InputStream in = Files.newInputStream(file)) {
            Object yaml = new Yaml().load(in);
            return new ObjectMapper().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                    .convertValue(yaml, Releases.class).releases();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private AliasPage entry(ChartAliases.Alias alias, List<ChartAliases.Alias> all) {
        Run run = alias.run();
        String link = alias.directory() + "/";

        List<AliasPage.Copy> copies = new ArrayList<>();
        Set<String> names = new TreeSet<>();
        for (String file : files(run.charts())) {
            String name = aliasName(file, alias.scenario());
            String source = run.charts().resolve(file).toAbsolutePath().toString();
            copies.add(new AliasPage.Copy("/" + link + name, source));
            if (config.aliases().legacyUrls() && alias.name().equals(ChartAliases.LATEST)) {
                legacyPaths(alias, name).forEach(legacy -> copies.add(new AliasPage.Copy(legacy, source)));
            }
            chartName(name).ifPresent(names::add);
        }

        List<AliasPage.Sibling> siblings = all.stream()
                .filter(a -> a.benchmark().equals(alias.benchmark()))
                .map(a -> new AliasPage.Sibling(a.scenario(), a.name(), "/" + a.directory() + "/", a.equals(alias)))
                .toList();

        String described = describe(alias);
        boolean fallback = !alias.name().equals(ChartAliases.LATEST) && !alias.name().equals(ChartAliases.LATEST_LTS)
                && !MinorVersion.of(alias.name()).equals(run.minor());
        String summary = fallback
                ? "There is no %s run on Quarkus %s yet, so these charts are from the newest run on an older version: Quarkus %s, on %s."
                        .formatted(alias.scenario(), alias.name(), run.version(), run.id())
                : "These charts are from the %s run on Quarkus %s, started on %s.".formatted(alias.scenario(), run.version(), run.id());

        return new AliasPage(alias.directory(), link, "%s (%s, %s)".formatted(alias.benchmark(), alias.scenario(), described),
                "%s: %s".formatted(alias.benchmark(), described), summary, alias.benchmark(), alias.scenario(),
                alias.name(), run.id(), run.version(), fallback, groups(names), siblings, copies);
    }

    private static String describe(ChartAliases.Alias alias) {
        return switch (alias.name()) {
            case ChartAliases.LATEST -> alias.scenario() + ", latest";
            case ChartAliases.LATEST_LTS -> alias.scenario() + ", latest LTS";
            default -> alias.scenario() + ", Quarkus " + alias.name();
        };
    }

    static List<AliasPage.Group> groups(Set<String> names) {
        Map<String, List<AliasPage.Chart>> byGroup = new LinkedHashMap<>();
        List<String> metrics = new ArrayList<>(METRICS.keySet());
        names.stream()
                .map(name -> {
                    int at = name.indexOf("-for-");
                    return new String[] { name.substring(0, at), name.substring(at + "-for-".length()), name };
                })
                .sorted(Comparator.<String[]> comparingInt(c -> c[1].equals(MAIN_GROUP) ? 0 : 1)
                        .thenComparing(c -> c[1])
                        .thenComparingInt(c -> metrics.contains(c[0]) ? metrics.indexOf(c[0]) : metrics.size())
                        .thenComparing(c -> c[0]))
                .forEach(c -> byGroup.computeIfAbsent(c[1], g -> new ArrayList<>())
                        .add(new AliasPage.Chart(c[0], METRICS.getOrDefault(c[0], humanize(c[0])), c[2])));
        return byGroup.entrySet().stream()
                .map(e -> new AliasPage.Group(e.getKey(), humanize(e.getKey()), e.getValue()))
                .toList();
    }

    /**
     * throughput-for-all-light.svg becomes throughput-for-all, if it is one of a chart's files
     */
    static Optional<String> chartName(String file) {
        for (String format : FORMATS) {
            for (String theme : THEMES) {
                String suffix = "-" + theme + "." + format;
                if (file.endsWith(suffix) && file.contains("-for-")) {
                    return Optional.of(file.substring(0, file.length() - suffix.length()));
                }
            }
        }
        return Optional.empty();
    }

    private static String humanize(String id) {
        String words = id.replace('-', ' ');
        return words.isEmpty() ? words : Character.toUpperCase(words.charAt(0)) + words.substring(1);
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
