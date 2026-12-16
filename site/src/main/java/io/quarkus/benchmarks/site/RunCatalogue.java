package io.quarkus.benchmarks.site;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import org.jboss.logging.Logger;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Finds the runs that have charts: results/{benchmark}/{run}/metrics.json, with the charts in images/{benchmark}/{run}.
 */
final class RunCatalogue {

    private static final Logger LOG = Logger.getLogger(RunCatalogue.class);
    private static final String METRICS = "metrics.json";
    // The perf lab named runs like this before it switched to ISO timestamps
    private static final DateTimeFormatter OLD_RUN_NAME = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss");

    private final ObjectMapper mapper = new ObjectMapper();

    List<Run> find(Path resultsDir, Path imagesDir, String defaultScenario) {
        List<Run> runs = new ArrayList<>();
        for (Path benchmark : directories(resultsDir)) {
            for (Path run : directories(benchmark)) {
                Path charts = imagesDir.resolve(benchmark.getFileName().toString()).resolve(run.getFileName().toString());
                Path metrics = run.resolve(METRICS);
                if (Files.isRegularFile(metrics) && Files.isDirectory(charts)) {
                    read(benchmark.getFileName().toString(), run.getFileName().toString(), metrics, charts, defaultScenario)
                            .ifPresent(runs::add);
                }
            }
        }
        return runs;
    }

    private Optional<Run> read(String benchmark, String id, Path metrics, Path charts, String defaultScenario) {
        JsonNode config;
        try {
            config = mapper.readTree(metrics.toFile()).path("config");
        } catch (IOException e) {
            LOG.warnf("Leaving out %s/%s, as its %s cannot be read: %s", benchmark, id, METRICS, e.getMessage());
            return Optional.empty();
        }
        String version = config.path("quarkus").path("version").asText("");
        Optional<Instant> time = parseTime(id);
        try {
            MinorVersion.of(version);
        } catch (IllegalArgumentException e) {
            LOG.warnf("Leaving out %s/%s, as it has no Quarkus version", benchmark, id);
            return Optional.empty();
        }
        if (time.isEmpty()) {
            LOG.warnf("Leaving out %s/%s, as its name is not a timestamp", benchmark, id);
            return Optional.empty();
        }
        String scenario = config.path("repo").path("scenario").asText("");
        return Optional.of(new Run(benchmark, id, scenario.isBlank() ? defaultScenario : scenario, version, time.get(), charts));
    }

    static Optional<Instant> parseTime(String id) {
        try {
            return Optional.of(Instant.parse(id));
        } catch (DateTimeParseException e) {
            try {
                return Optional.of(LocalDateTime.parse(id, OLD_RUN_NAME).toInstant(ZoneOffset.UTC));
            } catch (DateTimeParseException e2) {
                return Optional.empty();
            }
        }
    }

    private static List<Path> directories(Path dir) {
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        try (Stream<Path> children = Files.list(dir)) {
            return children.filter(Files::isDirectory).sorted().toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
