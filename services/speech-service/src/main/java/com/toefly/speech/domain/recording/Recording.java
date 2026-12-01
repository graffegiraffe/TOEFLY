package com.toefly.speech.domain.recording;

import com.toefly.speech.domain.recording.RecordingRejectedException.Reason;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * One spoken answer (docs/03 §6.7). The audio lives in R2 for 90 days (INV-SPC-02); the submission and item it answers
 * become known when assessment asks to evaluate it.
 */
public record Recording(
        UUID id,
        UUID userId,
        UUID idempotencyKey,
        RecordingStatus status,
        String objectKey,
        String contentType,
        long sizeBytes,
        long durationMs,
        @Nullable UUID submissionId,
        @Nullable Integer itemOrdinal,
        boolean audioDeleted,
        Instant createdAt,
        @Nullable Instant uploadedAt,
        Instant expiresAt) {

    public static final String CONTENT_TYPE = "audio/wav";
    public static final long MAX_BYTES = 2L * 1024 * 1024;
    public static final long MAX_DURATION_MS = 60_000;
    public static final Duration RETENTION = Duration.ofDays(90);
    public static final Duration UPLOAD_WINDOW = Duration.ofMinutes(5);
    public static final Duration LISTEN_WINDOW = Duration.ofMinutes(10);

    /** A recording waiting for its upload; the declared size and length are checked again against the object. */
    public static Recording start(
            UUID id,
            UUID userId,
            UUID idempotencyKey,
            String contentType,
            long sizeBytes,
            long durationMs,
            Instant now) {
        if (!CONTENT_TYPE.equals(contentType)) {
            throw new RecordingRejectedException(Reason.UNSUPPORTED_AUDIO, "only audio/wav is accepted");
        }
        checkLimits(sizeBytes, durationMs);
        return new Recording(
                id,
                userId,
                idempotencyKey,
                RecordingStatus.PENDING_UPLOAD,
                objectKey(userId, id),
                contentType,
                sizeBytes,
                durationMs,
                null,
                null,
                false,
                now,
                null,
                now.plus(RETENTION));
    }

    public static String objectKey(UUID userId, UUID recordingId) {
        return "users/" + userId + "/recordings/" + recordingId + ".wav";
    }

    /** The object passed the content check; the real size and length replace the declared ones. */
    public Recording uploaded(long objectBytes, WavHeader header, Instant now) {
        if (status != RecordingStatus.PENDING_UPLOAD) {
            return this;
        }
        checkLimits(objectBytes, header.durationMs());
        return new Recording(
                id,
                userId,
                idempotencyKey,
                RecordingStatus.UPLOADED,
                objectKey,
                contentType,
                objectBytes,
                header.durationMs(),
                submissionId,
                itemOrdinal,
                false,
                createdAt,
                now,
                now.plus(RETENTION));
    }

    /** Transcribed and assessed for an item of a submission. */
    public Recording processed(UUID submission, @Nullable Integer ordinal) {
        return new Recording(
                id,
                userId,
                idempotencyKey,
                status == RecordingStatus.EXPIRED ? status : RecordingStatus.PROCESSED,
                objectKey,
                contentType,
                sizeBytes,
                durationMs,
                submission,
                ordinal,
                audioDeleted,
                createdAt,
                uploadedAt,
                expiresAt);
    }

    /** The audio left R2; the row, transcript and scores stay. */
    public Recording expired() {
        return new Recording(
                id,
                userId,
                idempotencyKey,
                RecordingStatus.EXPIRED,
                objectKey,
                contentType,
                sizeBytes,
                durationMs,
                submissionId,
                itemOrdinal,
                true,
                createdAt,
                uploadedAt,
                expiresAt);
    }

    /** The audio can be fetched and processed. */
    public boolean playable() {
        return !audioDeleted && (status == RecordingStatus.UPLOADED || status == RecordingStatus.PROCESSED);
    }

    public boolean ownedBy(UUID user) {
        return userId.equals(user);
    }

    private static void checkLimits(long sizeBytes, long durationMs) {
        if (sizeBytes > MAX_BYTES) {
            throw new RecordingRejectedException(Reason.TOO_LARGE, "a recording is at most 2 MB");
        }
        if (durationMs > MAX_DURATION_MS) {
            throw new RecordingRejectedException(Reason.TOO_LARGE, "a recording is at most 60 s");
        }
    }
}
