package io.quarkus.benchmarks.site;

import java.nio.file.Path;
import java.time.Instant;

/**
 * One benchmark run from the perf lab, with the charts the graphics generator drew for it.
 *
 * @param benchmark the benchmark, such as spring-quarkus-perf-comparison
 * @param id        the run's directory name, such as 2026-11-03T19:19:26Z
 * @param scenario  tuned or ootb
 * @param version   the Quarkus version it ran, such as 3.40.1.1
 * @param time      when it ran, which decides between runs of the same minor
 * @param charts    the directory holding its charts
 */
public record Run(String benchmark, String id, String scenario, String version, Instant time, Path charts) {

    public MinorVersion minor() {
        return MinorVersion.of(version);
    }

    /**
     * How the run is named in benchmarks.exclude
     */
    public String key() {
        return benchmark + "/" + id;
    }
}
