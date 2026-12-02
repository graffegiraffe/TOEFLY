package com.toefly.assessment.application.port.in;

import com.toefly.assessment.application.port.out.Cause;
import com.toefly.assessment.domain.speaking.SpeechPartialResult;
import java.time.Instant;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Aggregates {@code transcription-completed} and {@code pronunciation-assessed} until every recording of the version
 * is ready, then runs SpeakingGrader (docs/06 §5.5).
 */
public interface AssembleSpeakingEvaluationUseCase {

    void onTranscript(
            UUID submissionId,
            UUID recordingId,
            int itemOrdinal,
            SpeechPartialResult.TranscriptPart transcript,
            Cause cause,
            Predicate<Runnable> commitOnce);

    void onPronunciation(
            UUID submissionId,
            UUID recordingId,
            int itemOrdinal,
            SpeechPartialResult.PronunciationPart pronunciation,
            Cause cause,
            Predicate<Runnable> commitOnce);

    /** Defers Speaking versions still waiting for speech events past the assembler timeout. */
    int expireTimedOut(Instant now);
}
