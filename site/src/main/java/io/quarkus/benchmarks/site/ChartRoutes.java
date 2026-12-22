package io.quarkus.benchmarks.site;

import java.nio.file.Path;
import java.util.Optional;

import jakarta.enterprise.event.Observes;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import org.eclipse.microprofile.config.inject.ConfigProperty;

import io.quarkiverse.roq.generator.runtime.RoqSelection;
import io.quarkiverse.roq.generator.runtime.SelectedPath;
import io.vertx.ext.web.Router;

/**
 * Serves the chart aliases (so they work in dev mode), and has Roq write them into the generated site.
 */
@Singleton
public class ChartRoutes {

    @Inject
    ChartFiles charts;

    @ConfigProperty(name = "quarkus.http.root-path", defaultValue = "/")
    String rootPath;

    void route(@Observes Router router) {
        // Ahead of Roq, which would otherwise answer with its 404 page
        router.get().order(-100).handler(ctx -> {
            Optional<Path> chart = charts.file(relative(ctx.normalizedPath()));
            if (chart.isPresent()) {
                ctx.response().sendFile(chart.get().toString());
            } else {
                ctx.next();
            }
        });
    }

    @Produces
    @Singleton
    RoqSelection chartSelection() {
        return new RoqSelection(charts.files().keySet().stream()
                .map(path -> SelectedPath.builder().path(path).build())
                .toList());
    }

    private String relative(String path) {
        String root = rootPath.endsWith("/") ? rootPath.substring(0, rootPath.length() - 1) : rootPath;
        return !root.isEmpty() && path.startsWith(root + "/") ? path.substring(root.length()) : path;
    }
}
