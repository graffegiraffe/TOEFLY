package com.toefly.assessment.evals;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Deterministic SpeakingGrader evals (docs/06 §7.1, docs/12 phase 6 decision 15): Listen and Repeat is fully offline;
 * Take an Interview uses scripted content passes. Writes reports under {@code src/evals/reports/}. The datasets hold TST
 * texts and stay outside Git, so CI skips this run and replays the committed reports instead.
 *
 * <pre>./mvnw -Pevals -pl services/assessment-service test -Dtest=SpeakingGraderOfflineEvalTest</pre>
 */
class SpeakingGraderOfflineEvalTest {

    static List<String> suites() {
        return List.of(System.getProperty("evals.suites", "speaking-repeat,speaking-interview").split(","));
    }

    @ParameterizedTest
    @MethodSource("suites")
    @DisplayName("SpeakingGrader meets the Speaking thresholds of docs/06 §7.3 on synthetic fixtures")
    void runSuite(String suite) throws Exception {
        assumeTrue(
                Files.exists(EvalSupport.root().resolve("evals/data/" + suite + ".jsonl")),
                "dataset " + suite + " is not on this machine");
        List<SpeakingEvalCase> cases = EvalDataset.loadSpeaking(EvalSupport.root(), suite);
        SpeakingEvalRunner runner = new SpeakingEvalRunner(EvalSupport.SPEAKING);
        List<CaseResult> results = runner.run(cases);
        Map<String, Double> metrics = SpeakingMetrics.compute(suite, results);
        metrics.put("errors", (double) runner.errors.size());
        String promptKey = suite.startsWith("speaking-interview")
                ? "speaking.interview.content"
                : "speaking.repeat.rules";
        int promptVersion = suite.startsWith("speaking-interview")
                ? EvalSupport.latestPromptVersion(promptKey)
                : EvalSupport.SPEAKING.version();
        EvalReport report = EvalReport.speaking(suite, promptKey, promptVersion, metrics, results);
        Files.createDirectories(EvalSupport.reports());
        Path file = EvalSupport.reports().resolve(suite + ".json");
        Files.writeString(file, EvalDataset.JSON.writerWithDefaultPrettyPrinter().writeValueAsString(report) + "\n");
        System.out.println(SpeakingMetrics.markdown(suite, metrics));
        assertThat(runner.errors).as("case failures for " + suite).isEmpty();
        assertThat(SpeakingMetrics.failures(suite, metrics))
                .as("metrics below Speaking thresholds for " + suite)
                .isEmpty();
    }
}
