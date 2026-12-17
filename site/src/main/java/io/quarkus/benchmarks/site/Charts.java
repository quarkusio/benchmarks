package io.quarkus.benchmarks.site;

import java.util.List;

import io.quarkiverse.roq.data.runtime.annotations.DataMapping;

/**
 * The chart aliases in data/charts.json, which {@link ChartCataloger} writes before the site is built.
 */
@DataMapping(value = "charts", type = DataMapping.Type.ARRAY_FILE)
public record Charts(List<AliasCharts> aliases) {
}
