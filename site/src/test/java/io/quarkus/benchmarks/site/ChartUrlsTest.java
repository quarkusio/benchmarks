package io.quarkus.benchmarks.site;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;

/**
 * Requests the chart URLs from the site, built from the sample runs in src/test/fixtures:
 * <ul>
 * <li>2026-11-03T19:19:26Z: tuned, 3.40.1.1</li>
 * <li>2026-12-01T00:00:00Z: tuned, 3.40.2, but excluded</li>
 * <li>2026-08-01_10-00-00: tuned, 3.38.2</li>
 * <li>2026-03-01_10-00-00: no scenario recorded (so tuned), 3.32.4, below min-version</li>
 * <li>2026-04-01_10-00-00: ootb, 3.34.1</li>
 * </ul>
 * The release list (src/test/fixtures/data/releases.yaml) has 3.33 and 3.40 as LTS releases, and 4.0 upcoming.
 * Each run has two charts, throughput-for-all-light.svg and composite-for-main-comparison-dark.png (so two groups, and
 * both formats), and each chart file holds the name of its run, so the tests can tell which run a URL serves.
 */
@QuarkusTest
class ChartUrlsTest {

    private static final String BENCHMARK = "spring-quarkus-perf-comparison";
    private static final String LATEST_TUNED = "2026-11-03T19:19:26Z";
    private static final String TUNED_338 = "2026-08-01_10-00-00";
    private static final String TUNED_332 = "2026-03-01_10-00-00";
    private static final String OOTB_334 = "2026-04-01_10-00-00";

    private final HttpClient client = HttpClient.newHttpClient();

    @TestHTTPResource("/")
    URI root;

    @ParameterizedTest(name = "{0}/{1} is run {2}")
    @CsvSource({
            "tuned, latest, " + LATEST_TUNED,
            "tuned, latest-lts, " + LATEST_TUNED,
            "tuned, 3.40, " + LATEST_TUNED,
            "tuned, 3.39, " + TUNED_338, // fallback
            "tuned, 3.38, " + TUNED_338,
            "tuned, 3.34, " + TUNED_332, // fallback, to a run that is below min-version itself
            "tuned, 3.33, " + TUNED_332, // fallback
            "ootb, latest, " + OOTB_334,
            "ootb, 3.34, " + OOTB_334,
            "ootb, 3.40, " + OOTB_334, // fallback
    })
    void aliasesServeTheirRunsCharts(String scenario, String alias, String run) throws Exception {
        String dir = BENCHMARK + "/" + scenario + "/" + alias + "/";
        assertChart(dir + "throughput-for-all-light.svg", run, "image/svg+xml");
        assertChart(dir + "composite-for-main-comparison-dark.png", run, "image/png");
    }

    @ParameterizedTest(name = "{0} is the latest tuned run")
    @ValueSource(strings = {
            "tuned/" + BENCHMARK + "-latest-tuned-throughput-for-all-light.svg",
            "tuned/" + BENCHMARK + "-latest-tuned-composite-for-main-comparison-dark.png",
            BENCHMARK + "/tuned/results-latest-tuned-throughput-for-all-light.svg",
            BENCHMARK + "/tuned/results-latest-tuned-composite-for-main-comparison-dark.png",
    })
    void oldLatestUrlsStillWork(String path) throws Exception {
        assertChart(path, LATEST_TUNED, path.endsWith(".svg") ? "image/svg+xml" : "image/png");
    }

    @Test
    void oldLatestUrlsForOotb() throws Exception {
        assertChart("ootb/" + BENCHMARK + "-latest-ootb-throughput-for-all-light.svg", OOTB_334, "image/svg+xml");
        assertChart(BENCHMARK + "/ootb/results-latest-ootb-throughput-for-all-light.svg", OOTB_334, "image/svg+xml");
    }

    @ParameterizedTest(name = "{0} is not found")
    @ValueSource(strings = {
            BENCHMARK + "/tuned/3.32/throughput-for-all-light.svg", // below min-version
            BENCHMARK + "/tuned/4.0/throughput-for-all-light.svg", // upcoming, with no run
            BENCHMARK + "/ootb/3.33/throughput-for-all-light.svg", // no ootb run on it or before it
            BENCHMARK + "/ootb/latest-lts/throughput-for-all-light.svg", // no ootb run on an LTS
            BENCHMARK + "/tuned/latest/no-such-chart-light.svg",
            BENCHMARK + "/tuned/3.32/",
            // The run's own charts are not on the site
            BENCHMARK + "/" + TUNED_338 + "/metrics-tuned-throughput-for-all-light.svg",
    })
    void missingUrlsAreNotFound(String path) throws Exception {
        assertEquals(404, get(path).statusCode(), path);
    }

    @Test
    void theExcludedRunIsNotLatest() throws Exception {
        // It is newer than the latest, and on 3.40
        assertChart(BENCHMARK + "/tuned/latest/throughput-for-all-light.svg", LATEST_TUNED, "image/svg+xml");
        assertChart(BENCHMARK + "/tuned/3.40/throughput-for-all-light.svg", LATEST_TUNED, "image/svg+xml");
    }

    @Test
    void indexPageShowsTheAliasCharts() throws Exception {
        HttpResponse<String> page = get(BENCHMARK + "/tuned/3.40/");
        assertEquals(200, page.statusCode());
        assertTrue(page.headers().firstValue("content-type").orElse("").startsWith("text/html"));
        String html = page.body();
        assertTrue(html.contains("Quarkus 3.40.1.1"), html);
        assertTrue(html.contains("src=\"throughput-for-all-light.svg\""), html);
        assertTrue(html.contains("src=\"composite-for-main-comparison-dark.svg\""), html);
        assertTrue(html.contains("href=\"/benchmarks/" + BENCHMARK + "/ootb/latest/\""), html);
    }

    @Test
    void fallbackIndexPageSaysSo() throws Exception {
        HttpResponse<String> page = get(BENCHMARK + "/tuned/3.39/");
        assertEquals(200, page.statusCode());
        assertTrue(page.body().contains("There is no tuned run on Quarkus 3.39 yet"), page.body());
    }

    @Test
    void everyAliasHasAnIndexPage() throws Exception {
        for (String alias : new String[] { "tuned/latest", "tuned/latest-lts", "tuned/3.33", "tuned/3.40", "ootb/latest",
                "ootb/3.40" }) {
            assertEquals(200, get(BENCHMARK + "/" + alias + "/").statusCode(), alias);
        }
    }

    private void assertChart(String path, String run, String contentType) throws Exception {
        HttpResponse<String> response = get(path);
        assertEquals(200, response.statusCode(), path);
        assertEquals(contentType, response.headers().firstValue("content-type").orElse("").split(";")[0], path);
        assertTrue(response.body().contains("run=" + run + " "),
                "%s should be from run %s, but is: %s".formatted(path, run, response.body()));
    }

    private HttpResponse<String> get(String path) throws IOException, InterruptedException {
        return client.send(HttpRequest.newBuilder(root.resolve(path)).build(), HttpResponse.BodyHandlers.ofString());
    }
}
