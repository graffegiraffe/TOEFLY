package com.toefly.aigateway.adapter.out.template;

import static org.assertj.core.api.Assertions.assertThat;

import com.toefly.aigateway.adapter.out.schema.JsonOutputSchemaAdapter;
import com.toefly.aigateway.application.port.out.PromptSourcePort;
import com.toefly.aigateway.domain.prompt.PromptVersion;
import com.toefly.aigateway.domain.routing.AiUseCase;
import com.toefly.aigateway.domain.safety.GuardPolicy;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayName("prompts of content-factory (docs/08 §8.9, docs/12 stage 9)")
class FactoryPromptsTest {

    /** The drafts content-factory records for its tests: one source of truth for the generator's output. */
    static final Path DRAFTS = Path.of("../content-factory/src/test/resources/fixtures/drafts");

    final Map<String, PromptVersion> prompts = new PromptFileSource("classpath:prompts", Clock.systemUTC())
            .load().stream()
                    .map(PromptSourcePort.Source::version)
                    .filter(v -> v.key().startsWith("factory."))
                    .collect(Collectors.toMap(v -> v.key() + ":" + v.version(), Function.identity()));
    final JsonOutputSchemaAdapter schemas = new JsonOutputSchemaAdapter();

    @ParameterizedTest
    @ValueSource(
            strings = {
                "COMPLETE_THE_WORDS",
                "READ_DAILY_LIFE",
                "READ_ACADEMIC_PASSAGE",
                "LISTEN_CHOOSE_RESPONSE",
                "LISTEN_CONVERSATION",
                "LISTEN_ANNOUNCEMENT",
                "LISTEN_ACADEMIC_TALK",
                "BUILD_A_SENTENCE",
                "WRITE_EMAIL",
                "WRITE_ACADEMIC_DISCUSSION",
                "LISTEN_AND_REPEAT",
                "TAKE_AN_INTERVIEW"
            })
    @DisplayName("one generation prompt per task type: output guarded, the recorded draft fits its schema")
    void generation(String taskType) throws IOException {
        PromptVersion prompt = prompts.get("factory.generate." + taskType + ":1");

        assertThat(prompt).isNotNull();
        assertThat(prompt.useCase()).isEqualTo(AiUseCase.ITEM_GENERATION);
        assertThat(prompt.guardPolicy()).isEqualTo(GuardPolicy.GENERATED_CONTENT);
        assertThat(prompt.system())
                .contains("$targetCefr$", "$targetDifficulty$")
                .doesNotContain("```");
        assertThat(prompt.user()).contains("$examples$", "$topicArea$", "$avoidTopics$", "$seed$", "$feedback$");
        String draft = Files.readString(DRAFTS.resolve(taskType + ".json"));
        assertThat(schemas.validate(prompt.outputSchema(), schemas.parse(draft)))
                .isEmpty();
        assertThat(schemas.validate(prompt.outputSchema(), schemas.parse(draft.replace("\"topic\"", "\"theme\""))))
                .isNotEmpty();
    }

    @Test
    @DisplayName("docs/06 §5.8: the solver answers with option text, confidence and other plausible answers")
    void solver() {
        PromptVersion solve = prompts.get("factory.solve:1");
        assertThat(solve.useCase()).isEqualTo(AiUseCase.ITEM_SOLVING);
        assertThat(solve.user()).contains("$kind$", "$material$", "$questions$");
        String answer = """
                {"answers": [{"ordinal": 1, "answer": "survive", "confidence": 0.9, "reasoning": "Context.",
                  "otherPlausible": []}]}
                """;
        assertThat(schemas.validate(solve.outputSchema(), schemas.parse(answer)))
                .isEmpty();
        assertThat(schemas.validate(solve.outputSchema(), schemas.parse(answer.replace("0.9", "1.7"))))
                .isNotEmpty();
    }

    @Test
    @DisplayName("docs/06 §5.8: the validator returns typed issues and PASS, FIX or REJECT")
    void validator() {
        PromptVersion validate = prompts.get("factory.validate:1");
        assertThat(validate.useCase()).isEqualTo(AiUseCase.ITEM_VALIDATION);
        assertThat(validate.system()).contains("$taskType$");
        String fix = """
                {"issues": [{"type": "ANSWER_CUE", "where": "item 2", "detail": "The prompt repeats the key."}],
                 "verdict": "FIX"}
                """;
        assertThat(schemas.validate(validate.outputSchema(), schemas.parse(fix)))
                .isEmpty();
        assertThat(schemas.validate(validate.outputSchema(), schemas.parse(fix.replace("FIX", "MAYBE"))))
                .isNotEmpty();
    }

    @Test
    void fourteenPrompts() {
        assertThat(prompts.keySet().stream()
                        .filter(k -> k.startsWith("factory.generate."))
                        .toList())
                .hasSize(12);
        assertThat(List.copyOf(prompts.keySet())).contains("factory.solve:1", "factory.validate:1");
    }
}
