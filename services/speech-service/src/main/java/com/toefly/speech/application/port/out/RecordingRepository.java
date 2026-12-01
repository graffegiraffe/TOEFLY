package com.toefly.speech.application.port.out;

import com.toefly.speech.domain.recording.PronunciationResult;
import com.toefly.speech.domain.recording.Recording;
import com.toefly.speech.domain.recording.Transcript;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Recordings with their latest transcript and pronunciation result (one of each per recording). */
public interface RecordingRepository {

    void insert(Recording recording);

    void update(Recording recording);

    Optional<Recording> find(UUID recordingId);

    Optional<Recording> findByIdempotencyKey(UUID userId, UUID idempotencyKey);

    /** Recordings whose audio is past {@code expiresAt} and still in R2. */
    List<Recording> findExpiring(Instant now, int limit);

    /** Recordings never uploaded since {@code before}. */
    List<Recording> findAbandoned(Instant before, int limit);

    void delete(UUID recordingId);

    List<Recording> findByUser(UUID userId);

    /** Removes every row of the user and returns the object keys whose audio is still in R2. */
    List<String> deleteUser(UUID userId);

    void saveTranscript(Transcript transcript);

    Optional<Transcript> findTranscript(UUID recordingId);

    void savePronunciation(PronunciationResult result);

    Optional<PronunciationResult> findPronunciation(UUID recordingId);
}
