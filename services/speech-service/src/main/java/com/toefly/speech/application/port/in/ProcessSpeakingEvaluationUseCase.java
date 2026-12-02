package com.toefly.speech.application.port.in;

import com.toefly.speech.application.port.out.SpeechEventPublisherPort.Cause;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Worker of {@code evaluation-requested} for Speaking (docs/04 §5.5): STT and pronunciation for each recording,
 * then {@code transcription-completed} and {@code pronunciation-assessed}.
 */
public interface ProcessSpeakingEvaluationUseCase {

    void process(
            UUID userId,
            UUID submissionId,
            String taskType,
            List<UUID> recordingIds,
            List<Integer> itemOrdinals,
            List<String> referenceTexts,
            Cause cause,
            Predicate<Runnable> commitOnce);
}
