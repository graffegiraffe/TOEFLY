package com.toefly.assessment.application.service;

import static com.toefly.assessment.application.service.Fakes.ONCE;
import static com.toefly.assessment.application.service.Fakes.REPEAT_ITEM_1;
import static com.toefly.assessment.application.service.Fakes.REPEAT_ITEM_2;
import static com.toefly.assessment.application.service.Fakes.REPEAT_SET;
import static com.toefly.assessment.application.service.Fakes.STUDENT_CALLER;
import static org.assertj.core.api.Assertions.assertThat;

import com.toefly.assessment.application.port.in.CreateSubmissionCommand;
import com.toefly.assessment.application.port.out.Cause;
import com.toefly.assessment.domain.evaluation.Evaluation;
import com.toefly.assessment.domain.speaking.SpeechPartialResult.AssessedWord;
import com.toefly.assessment.domain.speaking.SpeechPartialResult.PronunciationPart;
import com.toefly.assessment.domain.speaking.SpeechPartialResult.TranscriptPart;
import com.toefly.assessment.domain.speaking.SpeechPartialResult.WordTiming;
import com.toefly.assessment.domain.submission.AttemptMode;
import com.toefly.assessment.domain.submission.Submission;
import com.toefly.assessment.domain.submission.SubmissionStatus;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("SpeakingEvaluationAssembler: speech events → grade or defer")
class SpeakingEvaluationScenarioTest {

    private final Fakes app = new Fakes();

    @Test
    @DisplayName("AC-11.04 grades Listen and Repeat when both events arrive for every recording")
    void assemblesWhenBothEventsArrive() {
        SubmittedSpeak spoken = submitRepeat();
        emitTranscript(spoken.submission(), spoken.first(), 1, "The books are on the table.", true);
        emitPronunciation(spoken.submission(), spoken.first(), 1, "The books are on the table.", false, 92.0, 88.0);
        assertThat(spoken.submission().status()).isEqualTo(SubmissionStatus.EVALUATING);

        emitTranscript(spoken.submission(), spoken.second(), 3, "Please return them tomorrow.", true);
        emitPronunciation(spoken.submission(), spoken.second(), 3, "Please return them tomorrow.", false, 90.0, 85.0);

        assertThat(spoken.submission().status()).isEqualTo(SubmissionStatus.EVALUATED);
        Evaluation evaluation = app.submissions.ai(spoken.submission().id(), 1);
        assertThat(evaluation.finalScore()).isGreaterThanOrEqualTo(4.0);
        assertThat(evaluation.criteria()).extracting("criterion").containsExactly("accuracy", "pronunciation");
        assertThat(app.events.types()).contains("submission-evaluated");
        assertThat(app.speechPartials.list(spoken.submission().id(), 1)).isEmpty();
    }

    @Test
    @DisplayName("quotaExhausted on any recording defers the Speaking version")
    void defersOnQuotaExhausted() {
        SubmittedSpeak spoken = submitRepeat();
        emitTranscript(spoken.submission(), spoken.first(), 1, "The books are on the table.", true);
        emitPronunciation(spoken.submission(), spoken.first(), 1, "The books are on the table.", true, null, null);

        assertThat(spoken.submission().status()).isEqualTo(SubmissionStatus.EVALUATION_DEFERRED);
        assertThat(app.deferred.find(spoken.submission().id(), 1)).isPresent();
        assertThat(app.events.types()).containsExactly("evaluation-requested");
    }

    private SubmittedSpeak submitRepeat() {
        Submission submission = app.commands.create(
                STUDENT_CALLER, new CreateSubmissionCommand(REPEAT_SET, null, null, AttemptMode.PRACTICE));
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        app.commands.attachRecording(STUDENT_CALLER, submission.id(), REPEAT_ITEM_1, first, null);
        app.commands.attachRecording(STUDENT_CALLER, submission.id(), REPEAT_ITEM_2, second, null);
        app.commands.submit(STUDENT_CALLER, submission.id());
        return new SubmittedSpeak(submission, first, second);
    }

    private void emitTranscript(Submission submission, UUID recordingId, int ordinal, String text, boolean available) {
        List<WordTiming> words = List.of(
                new WordTiming("the", 0, 120, 0.9),
                new WordTiming("books", 130, 400, 0.95),
                new WordTiming("are", 410, 520, 0.9),
                new WordTiming("on", 530, 600, 0.9),
                new WordTiming("the", 610, 700, 0.9),
                new WordTiming("table", 710, 1100, 0.92));
        TranscriptPart transcript = new TranscriptPart(available, text, words, 1500, false, available ? null : 300);
        app.speaking.onTranscript(submission.id(), recordingId, ordinal, transcript, Cause.none(), ONCE);
    }

    private void emitPronunciation(
            Submission submission,
            UUID recordingId,
            int ordinal,
            String reference,
            boolean quotaExhausted,
            Double accuracy,
            Double fluency) {
        PronunciationPart pronunciation = new PronunciationPart(
                quotaExhausted,
                quotaExhausted ? "UNAVAILABLE" : "ASSESSED",
                reference,
                reference,
                accuracy,
                fluency,
                100.0,
                80.0,
                accuracy,
                List.of(new AssessedWord("books", accuracy == null ? 0 : accuracy, "None", 130, 270, List.of())),
                quotaExhausted ? 3600 : null);
        app.speaking.onPronunciation(submission.id(), recordingId, ordinal, pronunciation, Cause.none(), ONCE);
    }

    private record SubmittedSpeak(Submission submission, UUID first, UUID second) {}
}
