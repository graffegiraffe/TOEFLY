package com.toefly.assessment.application.port.out;

import com.toefly.assessment.domain.speaking.SpeechPartialResult;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Partial STT / pronunciation rows keyed by submission version and recording. */
public interface SpeechPartialResultRepository {

    void upsert(SpeechPartialResult result);

    Optional<SpeechPartialResult> find(UUID submissionId, int versionNo, UUID recordingId);

    List<SpeechPartialResult> list(UUID submissionId, int versionNo);

    void deleteAll(UUID submissionId, int versionNo);

    /** Versions that already received at least one speech result and whose oldest row is before {@code before}. */
    List<SubmissionVersionRef> awaitingSinceBefore(java.time.Instant before);

    record SubmissionVersionRef(UUID submissionId, int versionNo) {}
}
