package com.toefly.assessment.domain.submission;

import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * One item answer of a Speaking version (docs/03 §5). Writing versions keep the text on {@link SubmissionVersion};
 * Speaking versions keep one row per answered item.
 */
public record SubmissionResponse(
        UUID id,
        UUID submissionId,
        int versionNo,
        UUID itemId,
        int itemOrdinal,
        @Nullable UUID recordingId) {

    public static SubmissionResponse attach(
            UUID submissionId, int versionNo, UUID itemId, int itemOrdinal, UUID recordingId) {
        return new SubmissionResponse(UUID.randomUUID(), submissionId, versionNo, itemId, itemOrdinal, recordingId);
    }

    public SubmissionResponse withRecording(UUID recordingId) {
        return new SubmissionResponse(id, submissionId, versionNo, itemId, itemOrdinal, recordingId);
    }
}
