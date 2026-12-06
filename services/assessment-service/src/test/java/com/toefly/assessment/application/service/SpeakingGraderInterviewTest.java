package com.toefly.assessment.application.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.toefly.assessment.application.port.out.TaskContent;
import com.toefly.assessment.domain.evaluation.CriterionScore;
import com.toefly.assessment.domain.evaluation.MistakeCategory;
import com.toefly.assessment.domain.evaluation.Severity;
import com.toefly.assessment.domain.grading.PassOutput;
import com.toefly.assessment.domain.grading.RawComment;
import com.toefly.assessment.domain.speaking.SpeakingThresholds;
import com.toefly.assessment.domain.speaking.SpeechPartialResult;
import com.toefly.assessment.domain.speaking.SpeechPartialResult.PronunciationPart;
import com.toefly.assessment.domain.speaking.SpeechPartialResult.TranscriptPart;
import com.toefly.assessment.domain.speaking.SpeechPartialResult.WordTiming;
import com.toefly.assessment.domain.submission.TaskType;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("SpeakingGrader Take an Interview (docs/06 §5.5.3)")
class SpeakingGraderInterviewTest {

    static final String ANSWER = "Last year I visited a coastal town with my family and we walked along the harbour "
            + "every morning because the view was calm and the food was great";

    private final Fakes.ScriptedAi ai = new Fakes.ScriptedAi();
    private final SpeakingGrader grader = new SpeakingGrader(ai, SpeakingThresholds.defaults());

    @Test
    @DisplayName("AC-11.04.3 two agreeing passes give Delivery, Language use and Topic development for every question")
    void agreeingPasses() {
        for (int i = 0; i < 4; i++) {
            ai.answer("A", pass("A", 4, 4, 4, "FULL"));
            ai.answer("B", pass("B", 4, 4, 4, "FULL"));
        }
        GradingResult result = grade(answers(ANSWER, 4), true);

        assertThat(ai.requests).hasSize(8);
        assertThat(ai.requests)
                .allSatisfy(request -> assertThat(request.promptKey()).isEqualTo("speaking.interview.content"));
        assertThat(result.finalScore()).isBetween(3.0, 5.0);
        assertThat(result.criteria())
                .extracting(CriterionScore::criterion)
                .containsExactlyInAnyOrder("delivery", "languageUse", "topicDevelopment");
        assertThat(result.passes()).hasSize(8);
        assertThat(result.annotations()).isNotEmpty();
    }

    @Test
    @DisplayName("passes more than one band apart call pass C, which settles the score")
    void disagreeingPassesCallC() {
        ai.answer("A", pass("A", 2, 2, 2, "FULL"));
        ai.answer("B", pass("B", 5, 5, 5, "FULL"));
        ai.answer("C", pass("C", 4, 4, 4, "FULL"));
        for (int i = 0; i < 3; i++) {
            ai.answer("A", pass("A", 4, 4, 4, "FULL"));
            ai.answer("B", pass("B", 4, 4, 4, "FULL"));
        }
        GradingResult result = grade(answers(ANSWER, 4), true);

        assertThat(ai.requests).extracting(r -> r.passTag()).contains("C");
        assertThat(result.passes()).hasSize(9);
    }

    @Test
    @DisplayName("an answer that ignores the question is capped, and missing pronunciation still grades the content")
    void unansweredAndNoPronunciation() {
        for (int i = 0; i < 4; i++) {
            ai.answer("A", pass("A", 4, 4, 4, "NO"));
            ai.answer("B", pass("B", 4, 4, 4, "NO"));
        }
        GradingResult capped = grade(answers(ANSWER, 4), false);

        assertThat(capped.finalScore())
                .isLessThanOrEqualTo(SpeakingThresholds.defaults().interview().unansweredMax());
        assertThat(capped.degraded()).isTrue();
    }

    @Test
    @DisplayName("silence gives 0 on the question without asking the model")
    void silenceScoresZero() {
        List<String> texts = new ArrayList<>(answers(ANSWER, 3));
        texts.add("");
        for (int i = 0; i < 3; i++) {
            ai.answer("A", pass("A", 4, 4, 4, "FULL"));
            ai.answer("B", pass("B", 4, 4, 4, "FULL"));
        }
        GradingResult result = grade(texts, true);

        assertThat(ai.requests).hasSize(6);
        assertThat(result.finalScore()).isLessThan(4.0);
    }

    private static List<String> answers(String text, int count) {
        List<String> list = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            list.add(text);
        }
        return list;
    }

    private static PassOutput pass(String tag, int score, int languageUse, int topic, String answered) {
        return new PassOutput(
                tag,
                score,
                List.of(
                        new CriterionScore("languageUse", languageUse, "range"),
                        new CriterionScore("topicDevelopment", topic, "examples")),
                List.of(),
                List.of(new RawComment(
                        "coastal town",
                        1,
                        MistakeCategory.GRAMMAR,
                        "GRAMMAR.ARTICLES",
                        Severity.MINOR,
                        "Fine phrase.",
                        null)),
                List.of("Clear example."),
                List.of("Add a second detail."),
                "NO".equals(answered) ? List.of("ANSWERED_NO") : List.of(),
                "answeredQuestion=" + answered,
                "speaking.interview.content",
                1,
                "GROQ",
                "openai/gpt-oss-120b",
                false);
    }

    private GradingResult grade(List<String> texts, boolean pronunciationAssessed) {
        UUID submission = UUID.randomUUID();
        List<TaskContent.Item> items = new ArrayList<>();
        List<SpeechPartialResult> recordings = new ArrayList<>();
        for (int i = 0; i < texts.size(); i++) {
            int ordinal = i + 1;
            items.add(new TaskContent.Item(UUID.randomUUID(), ordinal, "Question " + ordinal + "?", null));
            String text = texts.get(i);
            List<WordTiming> words = new ArrayList<>();
            int at = 0;
            for (String word : text.isBlank() ? new String[0] : text.split(" ")) {
                // A long pause after the tenth word exercises the pause rule of Delivery.
                at += words.size() == 10 ? 2_500 : 120;
                words.add(new WordTiming(word, at, at + 280, 0.92));
                at += 280;
            }
            recordings.add(new SpeechPartialResult(
                    submission,
                    1,
                    UUID.randomUUID(),
                    ordinal,
                    new TranscriptPart(true, text, words, Math.max(at, 1_000), false, null),
                    new PronunciationPart(
                            false,
                            pronunciationAssessed ? "ASSESSED" : "UNAVAILABLE",
                            null,
                            text,
                            pronunciationAssessed ? 86.0 : null,
                            pronunciationAssessed ? 80.0 : null,
                            null,
                            pronunciationAssessed ? 75.0 : null,
                            pronunciationAssessed ? 84.0 : null,
                            List.of(),
                            null),
                    Instant.parse("2026-12-01T00:00:00Z")));
        }
        TaskContent task = new TaskContent(
                UUID.randomUUID(),
                1,
                TaskType.TAKE_AN_INTERVIEW,
                "Interview",
                List.of(),
                List.of(),
                0,
                0,
                0,
                null,
                null,
                items);
        return grader.grade(new SpeakingGradingInput(
                submission, 1, UUID.randomUUID(), TaskType.TAKE_AN_INTERVIEW, task, recordings));
    }
}
