package io.quarkus.benchmarks.site;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.BinaryOperator;
import java.util.stream.Collectors;

/**
 * Works out which run each chart alias stands for. Pure logic, so that the rules can be tested without a site.
 * <ul>
 * <li>{@code latest}: the newest run on the newest released minor</li>
 * <li>{@code latest-lts}: the newest run on the newest released LTS that has one</li>
 * <li>one per minor ({@code 3.40}, {@code 4.0}): the newest run on that minor. With fallback, a released minor that
 * has no run takes the newest run on an older minor, so links to it keep working. An upcoming minor only gets an
 * alias once it has a run of its own.</li>
 * </ul>
 */
public final class ChartAliases {

    public static final String LATEST = "latest";
    public static final String LATEST_LTS = "latest-lts";

    private static final Comparator<Run> NEWEST_LAST = Comparator.comparing(Run::time).thenComparing(Run::id);

    public record Alias(String benchmark, String scenario, String name, Run run) {

        /**
         * Where the alias's charts are, relative to the site root, such as spring-quarkus-perf-comparison/tuned/latest
         */
        public String directory() {
            return benchmark + "/" + scenario + "/" + name;
        }
    }

    /**
     * @param fallback   whether a released minor with no run takes the newest run on an older minor
     * @param minVersion no minor aliases below this one, to bound the size of the site; latest and latest-lts are not
     *                   affected
     */
    public record Settings(boolean fallback, Optional<MinorVersion> minVersion) {
    }

    private ChartAliases() {
    }

    public static List<Alias> resolve(List<Run> runs, List<Releases.Release> releases, Settings settings) {
        Map<MinorVersion, Releases.Release> releasesByMinor = releases.stream()
                .collect(Collectors.toMap(Releases.Release::minor, r -> r, keepFirst()));

        Map<String, Map<String, List<Run>>> grouped = runs.stream()
                .collect(Collectors.groupingBy(Run::benchmark, TreeMap::new,
                        Collectors.groupingBy(Run::scenario, TreeMap::new, Collectors.toList())));

        List<Alias> aliases = new ArrayList<>();
        grouped.forEach((benchmark, byScenario) -> byScenario.forEach((scenario, scenarioRuns) -> aliases
                .addAll(resolve(benchmark, scenario, scenarioRuns, releasesByMinor, settings))));
        return aliases;
    }

    private static List<Alias> resolve(String benchmark, String scenario, List<Run> runs,
            Map<MinorVersion, Releases.Release> releases, Settings settings) {
        NavigableMap<MinorVersion, Run> newestByMinor = runs.stream()
                .collect(Collectors.toMap(Run::minor, r -> r, BinaryOperator.maxBy(NEWEST_LAST), TreeMap::new));

        List<Alias> aliases = new ArrayList<>();

        // A minor the release list does not know yet (it lags a day at most) counts as released, so that it is not ignored
        newestByMinor.descendingMap().entrySet().stream()
                .filter(e -> !isUpcoming(releases, e.getKey()))
                .findFirst()
                .ifPresent(e -> aliases.add(new Alias(benchmark, scenario, LATEST, e.getValue())));

        releases.values().stream()
                .filter(Releases.Release::lts)
                .filter(r -> !r.upcoming())
                .map(Releases.Release::minor)
                .filter(newestByMinor::containsKey)
                .max(Comparator.naturalOrder())
                .ifPresent(minor -> aliases.add(new Alias(benchmark, scenario, LATEST_LTS, newestByMinor.get(minor))));

        Set<MinorVersion> minors = new TreeSet<>(newestByMinor.keySet());
        minors.addAll(releases.keySet());
        for (MinorVersion minor : minors) {
            if (settings.minVersion().isPresent() && minor.compareTo(settings.minVersion().get()) < 0) {
                continue;
            }
            Run run = newestByMinor.get(minor);
            if (run == null && settings.fallback() && !isUpcoming(releases, minor)) {
                run = Optional.ofNullable(newestByMinor.lowerEntry(minor)).map(Map.Entry::getValue).orElse(null);
            }
            if (run != null) {
                aliases.add(new Alias(benchmark, scenario, minor.toString(), run));
            }
        }
        return aliases;
    }

    private static boolean isUpcoming(Map<MinorVersion, Releases.Release> releases, MinorVersion minor) {
        Releases.Release release = releases.get(minor);
        return release != null && release.upcoming();
    }

    private static <T> BinaryOperator<T> keepFirst() {
        return (first, second) -> first;
    }
}
