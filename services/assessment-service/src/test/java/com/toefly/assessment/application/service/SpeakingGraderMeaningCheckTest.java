package com.toefly.assessment.application.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.toefly.assessment.application.port.out.TaskContent;
import com.toefly.assessment.domain.speaking.SpeakingThresholds;
import com.toefly.assessment.domain.speaking.SpeechPartialResult;
import com.toefly.assessment.domain.speaking.SpeechPartialResult.PronunciationPart;
import com.toefly.assessment.domain.speaking.SpeechPartialResult.TranscriptPart;
import com.toefly.assessment.domain.speaking.SpeechPartialResult.WordTiming;
import com.toefly.assessment.domain.submission.TaskType;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("SpeakingGrader REPEAT_MEANING_CHECK")
class SpeakingGraderMeaningCheckTest {

    private final Fakes.ScriptedAi ai = new Fakes.ScriptedAi();
    private final SpeakingGrader grader = new SpeakingGrader(ai, SpeakingThresholds.defaults());

    @Test
    @DisplayName("calls meaning check for content substitutions above the word-accuracy floor")
    void callsMeaningCheckOnContentSubstitution() {
        ai.meaning(false);
        String reference = "Please leave the spare keys at the front desk today.";
        String hypothesis = "Please leave the spare bags at the front desk today.";
        GradingResult result = grade(reference, hypothesis, 85, 80);
        assertThat(ai.meaningRequests).hasSize(1);
        assertThat(ai.meaningRequests.getFirst().referenceText()).isEqualTo(reference);
        assertThat(ai.meaningRequests.getFirst().hypothesisText()).isEqualTo(hypothesis);
        assertThat(result.finalScore()).isEqualTo(3.0);
    }

    @Test
    @DisplayName("skips meaning check when the hypothesis only changes forms or is an exact match")
    void skipsMeaningCheckForExactOrFormOnly() {
        String reference = "Please leave the spare keys at the front desk today.";
        grade(reference, reference, 90, 85);
        assertThat(ai.meaningRequests).isEmpty();
    }

    private GradingResult grade(String reference, String hypothesis, double accuracy, double fluency) {
        UUID submission = UUID.randomUUID();
        UUID recording = UUID.randomUUID();
        UUID itemId = UUID.randomUUID();
        TaskContent task = new TaskContent(
                UUID.randomUUID(),
                1,
                TaskType.LISTEN_AND_REPEAT,
                "Repeat.",
                List.of(),
                List.of(),
                0,
                0,
                0,
                null,
                null,
                List.of(new TaskContent.Item(itemId, 1, reference, null)));
        List<WordTiming> words = List.of(
                new WordTiming("please", 0, 200, 0.9),
                new WordTiming("leave", 210, 400, 0.9),
                new WordTiming("the", 410, 480, 0.9),
                new WordTiming("spare", 490, 700, 0.9),
                new WordTiming("bags", 710, 900, 0.9),
                new WordTiming("at", 910, 1000, 0.9),
                new WordTiming("the", 1010, 1100, 0.9),
                new WordTiming("front", 1110, 1300, 0.9),
                new WordTiming("desk", 1310, 1500, 0.9),
                new WordTiming("today", 1510, 1800, 0.9));
        SpeechPartialResult partial = new SpeechPartialResult(
                submission,
                1,
                recording,
                1,
                new TranscriptPart(true, hypothesis, words, 2000, false, null),
                new PronunciationPart(
                        false,
                        "ASSESSED",
                        reference,
                        hypothesis,
                        accuracy,
                        fluency,
                        100.0,
                        80.0,
                        accuracy,
                        List.of(),
                        null),
                Instant.parse("2026-12-01T00:00:00Z"));
        return grader.grade(new SpeakingGradingInput(
                submission, 1, UUID.randomUUID(), TaskType.LISTEN_AND_REPEAT, task, List.of(partial)));
    }
}
