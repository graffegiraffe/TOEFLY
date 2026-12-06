package com.toefly.assessment.evals;

import static org.assertj.core.api.Assertions.assertThat;

import com.toefly.assessment.adapter.out.client.AiGatewayGradingAdapter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Live SpeakingGrader evals (docs/12 phase 6, decision 15). Every spoken line is voiced by Azure TTS, transcribed by
 * Whisper and assessed by Azure pronunciation through ai-gateway, and the meaning check and interview content passes
 * run on the live models. The report goes to {@code src/evals/reports/<suite>-live.json}; replay checks it in CI.
 *
 * <p>{@code LOW_ACC} cases are left out: they stand for poor pronunciation with scripted low scores, which a TTS voice
 * cannot produce. They stay in the offline suite.
 *
 * <pre>./mvnw -Pevals -pl services/assessment-service test -Dtest=SpeakingGraderLiveEvalTest -Devals.live=true</pre>
 */
@EnabledIfSystemProperty(named = "evals.live", matches = "true")
class SpeakingGraderLiveEvalTest {

    static final Set<String> NOT_VOICEABLE = Set.of("LOW_ACC");

    static List<String> suites() {
        return List.of(System.getProperty("evals.suites", "speaking-repeat,speaking-interview").split(","));
    }

    @ParameterizedTest
    @MethodSource("suites")
    @DisplayName("SpeakingGrader meets the Speaking thresholds of docs/06 §7.3 on TTS audio through the live pipeline")
    void runSuite(String suite) throws Exception {
        List<SpeakingEvalCase> cases = EvalDataset.loadSpeaking(EvalSupport.root(), suite).stream()
                .filter(c -> c.distortion() == null || !NOT_VOICEABLE.contains(c.distortion()))
                .toList();
        List<SpeakingEvalCase> measured = new ArrayList<>();
        List<String> speechErrors = new ArrayList<>();
        try (LiveSpeech speech = LiveSpeech.fromEnvironment()) {
            for (SpeakingEvalCase c : cases) {
                try {
                    measured.add(speech.measure(c));
                } catch (RuntimeException failure) {
                    speechErrors.add(c.id() + ": " + failure.getMessage());
                    System.err.println("speech for " + c.id() + " failed: " + failure.getMessage());
                }
            }
            AiGatewayGradingAdapter ai = new AiGatewayGradingAdapter(speech.gradingClient());
            SpeakingEvalRunner runner = new SpeakingEvalRunner(EvalSupport.SPEAKING, c -> ai);
            List<CaseResult> results = runner.run(measured);
            Map<String, Double> metrics = SpeakingMetrics.compute(suite, results);
            metrics.put("errors", (double) (runner.errors.size() + speechErrors.size()));
            String promptKey = suite.startsWith("speaking-interview")
                    ? "speaking.interview.content"
                    : "speaking.repeat.rules";
            int promptVersion = suite.startsWith("speaking-interview")
                    ? EvalSupport.latestPromptVersion(promptKey)
                    : EvalSupport.SPEAKING.version();
            String liveSuite = suite + "-live";
            EvalReport report = EvalReport.speaking(liveSuite, promptKey, promptVersion, metrics, results);
            Files.createDirectories(EvalSupport.reports());
            Path file = EvalSupport.reports().resolve(liveSuite + ".json");
            Files.writeString(
                    file, EvalDataset.JSON.writerWithDefaultPrettyPrinter().writeValueAsString(report) + "\n");
            System.out.println(SpeakingMetrics.markdown(liveSuite, metrics));
            assertThat(speechErrors).as("speech failures for " + suite).isEmpty();
            assertThat(runner.errors).as("case failures for " + suite).isEmpty();
            assertThat(SpeakingMetrics.failures(liveSuite, metrics))
                    .as("metrics below Speaking thresholds for " + liveSuite)
                    .isEmpty();
        }
    }
}
