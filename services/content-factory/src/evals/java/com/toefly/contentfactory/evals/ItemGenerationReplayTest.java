package com.toefly.contentfactory.evals;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;

/**
 * Replay of the committed {@code item-generation} report in CI (docs/12 stage 9, decision 18): the prompt files must be
 * the ones the report was made with and the metrics must equal the ones recomputed from the cases. The thresholds of
 * docs/08 §11 are reported as warnings while the live sample is one set a type on free Groq.
 */
class ItemGenerationReplayTest {

    @Test
    void replaysTheItemGenerationReport() throws IOException {
        assertThat(FactoryEvals.REPORT).as("report of item-generation").exists();
        JsonNode report = FactoryEvals.read(FactoryEvals.REPORT);
        List<String> failures = new ArrayList<>();
        Map<String, String> hashes =
                FactoryEvals.JSON.convertValue(report.path("promptSha256"), new TypeReference<Map<String, String>>() {});
        FactoryEvals.promptHashes().forEach((key, sha) -> {
            if (!sha.equals(hashes.get(key))) {
                failures.add("prompt " + key + " changed after the report; run the live evals again");
            }
        });
        List<JsonNode> cases = new ArrayList<>();
        report.path("cases").forEach(cases::add);
        Map<String, Double> metrics = ItemGenerationMetrics.of(cases);
        Map<String, Double> stored =
                FactoryEvals.JSON.convertValue(report.path("metrics"), new TypeReference<Map<String, Double>>() {});
        if (!metrics.equals(stored)) {
            failures.add("stored metrics " + stored + " differ from recomputed " + metrics);
        }
        List<String> warnings = ItemGenerationMetrics.misses(metrics);

        StringBuilder summary = new StringBuilder("## Item generation evals\n\n| metric | value |\n|---|---|\n");
        metrics.forEach((k, v) -> summary.append("| ").append(k).append(" | ").append(v).append(" |\n"));
        if (!warnings.isEmpty()) {
            summary.append("\n**Below the thresholds of docs/08 §11 (warning):** ").append(warnings).append('\n');
        }
        Files.createDirectories(Path.of("target"));
        Files.writeString(
                Path.of("target/evals-summary.md"),
                summary + (failures.isEmpty() ? "" : "\n**Failures:** " + failures + "\n"));
        assertThat(failures).isEmpty();
    }
}
