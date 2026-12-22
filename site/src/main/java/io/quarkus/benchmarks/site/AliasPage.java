package io.quarkus.benchmarks.site;

import java.util.List;

/**
 * One chart alias, as written to data/charts.json by {@link ChartCataloger}. The charts collection makes a page of each, and
 * {@link ChartFiles} serves its copies of the charts.
 *
 * @param id       the alias, such as spring-quarkus-perf-comparison/tuned/3.40 (the collection's id key)
 * @param link     where its page and charts are, relative to the site root
 * @param title    the page title
 * @param heading  the page heading
 * @param summary  which run the charts are from, in a sentence
 * @param alias    latest, latest-lts, or a minor such as 3.40
 * @param run      the run the charts are from
 * @param version  the Quarkus version of that run
 * @param fallback whether the run is on an older minor, as the alias's own minor has no run
 * @param groups   the charts, by group of frameworks
 * @param siblings the other aliases of the same benchmark, for navigation
 * @param copies   the chart files the alias serves, and the run's files they are copies of
 */
public record AliasPage(String id, String link, String title, String heading, String summary, String benchmark,
        String scenario, String alias, String run, String version, boolean fallback, List<Group> groups,
        List<Sibling> siblings, List<Copy> copies) {

    /**
     * @param name the chart's file name without theme and format, such as throughput-for-main-comparison; the files are
     *             {name}-{light,dark}.{svg,png}
     */
    public record Chart(String metric, String title, String name) {
    }

    public record Group(String id, String title, List<Chart> charts) {
    }

    public record Sibling(String scenario, String alias, String link, boolean current) {
    }

    /**
     * @param path where the copy is served, relative to the site root, such as
     *             /spring-quarkus-perf-comparison/tuned/latest/throughput-for-all-light.svg
     * @param from the absolute path of the file it is a copy of
     */
    public record Copy(String path, String from) {
    }
}
