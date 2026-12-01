package com.toefly.speech.application.port.in;

import com.toefly.speech.domain.recording.PronunciationResult;
import com.toefly.speech.domain.recording.Recording;
import com.toefly.speech.domain.recording.Transcript;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Create, upload and read Speaking recordings (docs/05 §6.6). */
public interface RecordingUseCase {

    record UploadTicket(Recording recording, String uploadUrl, Map<String, String> uploadHeaders, Instant expiresAt) {}

    record RecordingView(Recording recording, Optional<String> audioUrl, Optional<Instant> audioUrlExpiresAt) {}

    record ExportRow(
            UUID recordingId,
            String status,
            long durationMs,
            Instant createdAt,
            boolean audioDeleted,
            UUID submissionId,
            Integer itemOrdinal,
            String transcript,
            Double pronScore) {}

    UploadTicket create(UUID userId, UUID idempotencyKey, String contentType, long sizeBytes, long durationMs);

    Recording completeUpload(UUID userId, UUID recordingId);

    RecordingView get(UUID userId, UUID recordingId);

    Transcript latestTranscript(UUID userId, UUID recordingId);

    PronunciationResult latestPronunciation(UUID userId, UUID recordingId);

    int expireDue(Instant now, int limit);

    int purgeAbandoned(Instant before, int limit);

    List<ExportRow> exportUser(UUID userId);

    void deleteUser(UUID userId);
}
