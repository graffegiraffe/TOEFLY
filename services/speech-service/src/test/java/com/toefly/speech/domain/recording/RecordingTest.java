package com.toefly.speech.domain.recording;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class RecordingTest {

    private static final Instant NOW = Instant.parse("2026-12-01T12:00:00Z");

    @Test
    void startsPendingWithCanonicalObjectKey() {
        UUID user = UUID.randomUUID();
        UUID id = UUID.randomUUID();
        Recording recording = Recording.start(id, user, UUID.randomUUID(), "audio/wav", 1000, 500, NOW);
        assertThat(recording.status()).isEqualTo(RecordingStatus.PENDING_UPLOAD);
        assertThat(recording.objectKey()).isEqualTo("users/" + user + "/recordings/" + id + ".wav");
        assertThat(recording.expiresAt()).isEqualTo(NOW.plus(Recording.RETENTION));
    }

    @Test
    void rejectsOversizedDeclaration() {
        assertThatThrownBy(() -> Recording.start(
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        "audio/wav",
                        Recording.MAX_BYTES + 1,
                        1,
                        NOW))
                .extracting(e -> ((RecordingRejectedException) e).reason())
                .isEqualTo(RecordingRejectedException.Reason.TOO_LARGE);
    }

    @Test
    @DisplayName("AC-31.05.1 expired keeps the row and marks audio deleted")
    void expiredKeepsMetadata() {
        Recording recording = Recording.start(
                        UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "audio/wav", 1000, 500, NOW)
                .uploaded(1000, new WavHeader(16_000, 1, 16, 32_000, 44), NOW)
                .expired();
        assertThat(recording.status()).isEqualTo(RecordingStatus.EXPIRED);
        assertThat(recording.audioDeleted()).isTrue();
        assertThat(recording.playable()).isFalse();
    }
}
