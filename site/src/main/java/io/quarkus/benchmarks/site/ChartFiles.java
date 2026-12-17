package io.quarkus.benchmarks.site;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

import jakarta.annotation.PostConstruct;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import org.jboss.logging.Logger;

/**
 * Every chart the aliases serve, by its path on the site (relative to the root path), with the file it is a copy of.
 * GitHub Pages cannot redirect, and redirects would not work for images anyway, so each alias is a full copy.
 * Which copies there are comes from data/charts.json (see {@link ChartCataloger}), so it always agrees with the aliases.
 */
@Singleton
public class ChartFiles {

    private static final Logger LOG = Logger.getLogger(ChartFiles.class);

    @Inject
    Instance<Charts> charts;

    private Map<String, Path> files = Map.of();

    @PostConstruct
    void index() {
        List<AliasCharts> aliases = charts.isResolvable() && charts.get().aliases() != null ? charts.get().aliases() : List.of();
        if (aliases.isEmpty()) {
            LOG.info("No chart aliases in data/charts.json");
        }
        Map<String, Path> files = new TreeMap<>();
        for (AliasCharts alias : aliases) {
            for (AliasCharts.Copy copy : alias.copies()) {
                files.put(copy.path(), Path.of(copy.from()));
            }
        }
        this.files = Map.copyOf(files);
    }

    public Map<String, Path> files() {
        return files;
    }

    public Optional<Path> file(String path) {
        return Optional.ofNullable(files.get(path));
    }
}
