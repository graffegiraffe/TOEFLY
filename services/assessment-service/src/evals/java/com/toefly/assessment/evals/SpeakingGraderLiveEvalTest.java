package com.toefly.assessment.evals;

import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

/**
 * Placeholder for a live Interview pass against ai-gateway once TTS recordings exist (docs/12 phase 6 decision 15).
 * Until then use the scripted offline suite:
 *
 * <pre>./mvnw -Pevals -pl services/assessment-service test -Dtest=SpeakingGraderOfflineEvalTest</pre>
 */
@EnabledIfSystemProperty(named = "evals.live", matches = "true")
class SpeakingGraderLiveEvalTest {

    @Test
    @Disabled("Live Interview evals need TTS fixtures; offline scripted suite is the CI path")
    @DisplayName("live speaking-interview against ai-gateway (not yet wired)")
    void liveInterview() {
        // Intentionally empty: SpeakingGraderOfflineEvalTest covers the suite with mocked content passes.
    }
}
