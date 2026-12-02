package com.toefly.assessment.evals;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

/**
 * Replay mode of {@code ai-evals.yml} (docs/12 phase 5b decision 3 / phase 6 decision 15): committed reports must
 * match the prompt or Speaking thresholds in the repository, and metrics must equal the ones recomputed from the
 * per-case results.
 */
class EvalReportReplayTest {

    @TestFactory
    @DisplayName("committed eval reports of WritingGrader and SpeakingGrader are current and consistent")
    Stream<DynamicTest> reports() throws IOException {
        List<Path> files;
        try (Stream<Path> listing = Files.list(EvalSupport.reports())) {
            files = listing.filter(p -> p.toString().endsWith(".json")).sorted().toList();
        }
        assertThat(files).as("eval reports in src/evals/reports").isNotEmpty();
        StringBuilder summary = new StringBuilder("## Evals of WritingGrader and SpeakingGrader (replay)\n\n");
        Stream<DynamicTest> tests = files.stream().map(file -> DynamicTest.dynamicTest(file.getFileName().toString(), () -> {
            EvalReport report = EvalDataset.JSON.readValue(Files.readString(file), EvalReport.class);
            boolean speaking = report.suite().startsWith("speaking-");
            assertThat(report.promptSha256())
                    .as(
                            "%s v%d changed after the last eval run: run the evals again",
                            report.promptKey(),
                            report.promptVersion())
                    .isEqualTo(EvalReport.expectedArtifactSha256(report));
            if (!speaking) {
                assertThat(report.anchorsSha256())
                        .as("anchors changed after the last eval run")
                        .isEqualTo(EvalReport.currentAnchorsSha256());
            } else if (report.suite().startsWith("speaking-repeat")) {
                assertThat(report.anchorsSha256())
                        .as("speaking.repeat.meaning changed after the last eval run")
                        .isEqualTo(EvalReport.currentPromptSha256("speaking.repeat.meaning", 1));
            }
            Map<String, Double> recomputed = speaking
                    ? SpeakingMetrics.compute(report.suite(), report.cases())
                    : Metrics.compute(report.cases());
            Map<String, Double> stored = report.metrics();
            // errors is bookkeeping from the live/offline run, not recomputed from cases
            Map<String, Double> comparable = new java.util.LinkedHashMap<>(stored);
            comparable.remove("errors");
            assertThat(speaking ? SpeakingMetrics.same(recomputed, comparable) : Metrics.same(recomputed, comparable))
                    .as("metrics match the per-case results")
                    .isTrue();
            if (speaking) {
                summary.append(SpeakingMetrics.markdown(report.suite(), recomputed)).append('\n');
                var below = SpeakingMetrics.failures(report.suite(), recomputed);
                if (!below.isEmpty()) {
                    summary.append("> **Failure:** below the Speaking thresholds of docs/06 §7.3: ")
                            .append(String.join(", ", below))
                            .append(".\n\n");
                    assertThat(below).as("Speaking thresholds for " + report.suite()).isEmpty();
                }
            } else {
                summary.append(Metrics.markdown(report.suite(), recomputed)).append('\n');
                var below = Metrics.failures(recomputed);
                if (!below.isEmpty()) {
                    summary.append("> **Warning:** below the thresholds of docs/06 §7.3: ")
                            .append(String.join(", ", below))
                            .append(". The gold scores come from an AI rater (docs/12 phase 5b decisions 2 and 3).\n\n");
                }
            }
            Files.createDirectories(EvalSupport.module().resolve("target"));
            Files.writeString(EvalSupport.module().resolve("target/evals-summary.md"), summary.toString());
        }));
        return tests;
    }
}
