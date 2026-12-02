package com.toefly.aigateway.adapter.out.template;

import static org.assertj.core.api.Assertions.assertThat;

import com.toefly.aigateway.adapter.out.schema.JsonOutputSchemaAdapter;
import com.toefly.aigateway.application.port.out.PromptSourcePort;
import com.toefly.aigateway.domain.prompt.PromptVersion;
import com.toefly.aigateway.domain.routing.AiUseCase;
import com.toefly.aigateway.domain.safety.GuardPolicy;
import java.time.Clock;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("prompts of SpeakingGrader (docs/06-ai-agent.md §5.5)")
class SpeakingPromptsTest {

    @Test
    @DisplayName("interview content and repeat meaning prompts load with schemas and eval suites")
    void loadsSpeakingPrompts() {
        List<PromptSourcePort.Source> sources = new PromptFileSource("classpath:prompts", Clock.systemUTC()).load();
        List<PromptVersion> speaking = sources.stream()
                .map(PromptSourcePort.Source::version)
                .filter(v -> v.key().startsWith("speaking."))
                .toList();
        assertThat(speaking)
                .extracting(v -> v.key() + ":" + v.version())
                .contains("speaking.interview.content:1", "speaking.repeat.meaning:1");
        JsonOutputSchemaAdapter schemas = new JsonOutputSchemaAdapter();
        for (PromptVersion version : speaking) {
            assertThat(version.guardPolicy()).isEqualTo(GuardPolicy.STUDENT_SUBMISSION);
            assertThat(version.outputSchema()).isNotBlank();
            assertThat(version.evalSuite()).startsWith("speaking-");
            if (version.key().equals("speaking.repeat.meaning")) {
                assertThat(version.useCase()).isEqualTo(AiUseCase.REPEAT_MEANING_CHECK);
                assertThat(version.untrusted()).containsExactly("hypothesisText");
                assertThat(schemas.validate(
                                version.outputSchema(),
                                schemas.parse("{\"meaningPreserved\":true,\"changedMeaningWords\":[\"bags\"]}")))
                        .isEmpty();
            } else {
                assertThat(version.useCase()).isEqualTo(AiUseCase.SPEAKING_CONTENT_GRADING);
            }
        }
    }
}
