package com.toefly.assessment.application.service;

import com.toefly.assessment.application.port.out.TaskContent;
import com.toefly.assessment.domain.speaking.SpeechPartialResult;
import com.toefly.assessment.domain.submission.TaskType;
import java.util.List;
import java.util.UUID;

/** Input of SpeakingGrader once every recording of the version has STT and pronunciation (docs/06 §5.5). */
public record SpeakingGradingInput(
        UUID submissionId,
        int versionNo,
        UUID userId,
        TaskType taskType,
        TaskContent task,
        List<SpeechPartialResult> recordings) {

    public SpeakingGradingInput {
        recordings = List.copyOf(recordings);
    }
}
