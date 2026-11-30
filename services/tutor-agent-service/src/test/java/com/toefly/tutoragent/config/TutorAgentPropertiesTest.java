package com.toefly.tutoragent.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.toefly.tutoragent.application.port.out.AiPort;
import java.time.Duration;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

class TutorAgentPropertiesTest {

    /** The longest {@code timeout} of a tutor-agent route in ai-gateway-routes.yaml (WEEKLY_REVIEW, REENGAGEMENT). */
    private static final Duration ROUTE_TIMEOUT = Duration.ofSeconds(60);

    @Test
    @DisplayName(
            "a background AI call can wait for quota and still answer before the client read timeout (docs/05 §9.3.8)")
    void readTimeoutCoversQuotaWaitAndModelCall() {
        TutorAgentProperties defaults = new Binder(new MapConfigurationPropertySource(Map.of()))
                .bindOrCreate("toefly.tutor-agent", TutorAgentProperties.class);

        assertThat(defaults.aiReadTimeout()).isEqualTo(Duration.ofSeconds(90));
        assertThat(Duration.ofMillis(AiPort.BACKGROUND_MAX_WAIT_MS).plus(ROUTE_TIMEOUT))
                .isLessThanOrEqualTo(defaults.aiReadTimeout());
    }
}
