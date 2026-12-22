package io.quarkus.benchmarks.site;

import java.util.List;

import io.quarkiverse.roq.data.runtime.annotations.DataMapping;

/**
 * The Quarkus release list in data/releases.yaml, which .github/workflows/sync-releases.yml copies from quarkus.io.
 */
@DataMapping("releases")
public record Releases(List<Release> releases) {

    /**
     * @param version  a minor stream, such as "3.40"
     * @param lts      whether it is a long-term support release
     * @param upcoming whether it has not been released yet
     */
    public record Release(String version, boolean lts, boolean upcoming) {

        public MinorVersion minor() {
            return MinorVersion.of(version);
        }
    }
}
