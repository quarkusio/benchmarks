package io.quarkus.benchmarks.site;

import java.util.List;

/**
 * One chart alias, as written to data/charts.json by {@link ChartCataloger}. {@link ChartFiles} serves its copies of the
 * charts.
 *
 * @param link   where its charts are, relative to the site root, such as spring-quarkus-perf-comparison/tuned/3.40/
 * @param copies the chart files the alias serves, and the run's files they are copies of
 */
public record AliasCharts(String link, List<Copy> copies) {

    /**
     * @param path where the copy is served, relative to the site root, such as
     *             /spring-quarkus-perf-comparison/tuned/latest/throughput-for-all-light.svg
     * @param from the absolute path of the file it is a copy of
     */
    public record Copy(String path, String from) {
    }
}
