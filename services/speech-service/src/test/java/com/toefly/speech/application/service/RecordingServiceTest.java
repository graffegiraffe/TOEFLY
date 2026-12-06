package com.toefly.speech.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.toefly.speech.application.port.in.ConsentRequiredException;
import com.toefly.speech.application.port.in.EntitlementRequiredException;
import com.toefly.speech.application.port.in.NotFoundException;
import com.toefly.speech.application.port.in.RecordingUseCase.UploadTicket;
import com.toefly.speech.application.port.out.AccessRepository;
import com.toefly.speech.application.port.out.ObjectStoragePort;
import com.toefly.speech.application.port.out.RecordingRepository;
import com.toefly.speech.domain.recording.PronunciationResult;
import com.toefly.speech.domain.recording.Recording;
import com.toefly.speech.domain.recording.RecordingRejectedException;
import com.toefly.speech.domain.recording.RecordingStatus;
import com.toefly.speech.domain.recording.Transcript;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("RecordingService: upload, playback, retention and erasure (docs/05 §6.6)")
class RecordingServiceTest {

    static final Instant NOW = Instant.parse("2026-12-01T12:00:00Z");

    private final Recordings recordings = new Recordings();
    private final Access access = new Access();
    private final Storage storage = new Storage();
    private final RecordingService service = new RecordingService(
            recordings, access, storage, new DirectTransactions(), Clock.fixed(NOW, ZoneOffset.UTC));
    private final UUID user = UUID.randomUUID();

    @Test
    @DisplayName("AC-10.01.5 create is idempotent per key and presigns the upload")
    void createIsIdempotent() {
        access.allow(user);
        UUID key = UUID.randomUUID();
        UploadTicket first = service.create(user, key, "audio/wav", 32_044, 1_000);
        UploadTicket again = service.create(user, key, "audio/wav", 32_044, 1_000);

        assertThat(again.recording().id()).isEqualTo(first.recording().id());
        assertThat(first.uploadUrl()).startsWith("http://put/");
        assertThat(first.expiresAt()).isEqualTo(NOW.plus(Recording.UPLOAD_WINDOW));
    }

    @Test
    @DisplayName("AC-31.01.4 no recording without voice consent or the SPEAKING entitlement")
    void guards() {
        assertThatThrownBy(() -> service.create(user, UUID.randomUUID(), "audio/wav", 32_044, 1_000))
                .isInstanceOf(ConsentRequiredException.class);
        access.consented.add(user);
        assertThatThrownBy(() -> service.create(user, UUID.randomUUID(), "audio/wav", 32_044, 1_000))
                .isInstanceOf(EntitlementRequiredException.class);
    }

    @Test
    @DisplayName("ADR-0035 a 16 kHz mono WAV completes the upload; anything else is rejected and removed")
    void completeUpload() {
        access.allow(user);
        Recording good = service.create(user, UUID.randomUUID(), "audio/wav", 32_044, 1_000)
                .recording();
        storage.objects.put(good.objectKey(), wav(16_000, 1, 32_000));
        Recording uploaded = service.completeUpload(user, good.id());
        assertThat(uploaded.status()).isEqualTo(RecordingStatus.UPLOADED);
        assertThat(service.completeUpload(user, good.id())).isEqualTo(uploaded);

        Recording bad = service.create(user, UUID.randomUUID(), "audio/wav", 32_044, 1_000)
                .recording();
        storage.objects.put(bad.objectKey(), "ID3 not a wav file at all, just bytes".getBytes());
        assertThatThrownBy(() -> service.completeUpload(user, bad.id())).isInstanceOf(RecordingRejectedException.class);
        assertThat(storage.objects).doesNotContainKey(bad.objectKey());

        Recording missing = service.create(user, UUID.randomUUID(), "audio/wav", 32_044, 1_000)
                .recording();
        assertThatThrownBy(() -> service.completeUpload(user, missing.id()))
                .isInstanceOf(RecordingRejectedException.class)
                .extracting(e -> ((RecordingRejectedException) e).reason())
                .isEqualTo(RecordingRejectedException.Reason.NOT_UPLOADED);
        assertThatThrownBy(() -> service.completeUpload(UUID.randomUUID(), good.id()))
                .isInstanceOf(NotFoundException.class);
    }

    @Test
    @DisplayName("the owner gets a playback URL and results; expired audio answers DELETED")
    void playbackAndResults() {
        access.allow(user);
        Recording recording = service.create(user, UUID.randomUUID(), "audio/wav", 32_044, 1_000)
                .recording();
        storage.objects.put(recording.objectKey(), wav(16_000, 1, 32_000));
        service.completeUpload(user, recording.id());

        assertThat(service.get(user, recording.id()).audioUrl())
                .hasValueSatisfying(url -> assertThat(url).startsWith("http://get/"));
        assertThatThrownBy(() -> service.latestTranscript(user, recording.id())).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> service.latestPronunciation(user, recording.id()))
                .isInstanceOf(NotFoundException.class);

        recordings.update(recordings.find(recording.id()).orElseThrow().expired());
        assertThatThrownBy(() -> service.get(user, recording.id()))
                .isInstanceOf(RecordingRejectedException.class)
                .extracting(e -> ((RecordingRejectedException) e).reason())
                .isEqualTo(RecordingRejectedException.Reason.DELETED);
    }

    @Test
    @DisplayName("AC-31.05.1 due recordings lose their audio, abandoned uploads are removed, erasure clears everything")
    void retentionAndErasure() {
        access.allow(user);
        Recording due = service.create(user, UUID.randomUUID(), "audio/wav", 32_044, 1_000)
                .recording();
        storage.objects.put(due.objectKey(), wav(16_000, 1, 32_000));
        service.completeUpload(user, due.id());
        Recording abandoned = service.create(user, UUID.randomUUID(), "audio/wav", 32_044, 1_000)
                .recording();

        assertThat(service.purgeAbandoned(NOW.plus(Duration.ofHours(1)), 10)).isEqualTo(1);
        assertThat(recordings.find(abandoned.id())).isEmpty();

        assertThat(service.expireDue(NOW.plus(Duration.ofDays(91)), 10)).isEqualTo(1);
        assertThat(storage.objects).doesNotContainKey(due.objectKey());
        assertThat(recordings.find(due.id()).orElseThrow().audioDeleted()).isTrue();

        assertThat(service.exportUser(user)).hasSize(1);
        service.deleteUser(user);
        assertThat(recordings.findByUser(user)).isEmpty();
        assertThat(access.deleted).contains(user);
    }

    static byte[] wav(int rate, int channels, int dataBytes) {
        ByteBuffer buffer = ByteBuffer.allocate(44 + dataBytes).order(ByteOrder.LITTLE_ENDIAN);
        buffer.put("RIFF".getBytes()).putInt(36 + dataBytes).put("WAVE".getBytes());
        buffer.put("fmt ".getBytes()).putInt(16).putShort((short) 1).putShort((short) channels);
        buffer.putInt(rate)
                .putInt(rate * channels * 2)
                .putShort((short) (channels * 2))
                .putShort((short) 16);
        buffer.put("data".getBytes()).putInt(dataBytes).put(new byte[dataBytes]);
        return buffer.array();
    }

    static final class DirectTransactions extends Transactions {
        DirectTransactions() {
            super(null);
        }

        @Override
        public <T> T once(Supplier<T> work) {
            return work.get();
        }

        @Override
        public void run(Runnable work) {
            work.run();
        }
    }

    static final class Access implements AccessRepository {
        final Set<UUID> consented = new HashSet<>();
        final Set<UUID> entitled = new HashSet<>();
        final List<UUID> deleted = new ArrayList<>();

        void allow(UUID user) {
            consented.add(user);
            entitled.add(user);
        }

        @Override
        public boolean voiceConsent(UUID userId) {
            return consented.contains(userId);
        }

        @Override
        public boolean entitled(UUID userId, String entitlement) {
            return entitled.contains(userId);
        }

        @Override
        public void consent(UUID userId, boolean granted, Instant changedAt) {}

        @Override
        public void entitlements(UUID userId, Collection<String> entitlements, long version, Instant at) {}

        @Override
        public void deleteUser(UUID userId) {
            deleted.add(userId);
        }
    }

    static final class Storage implements ObjectStoragePort {
        final Map<String, byte[]> objects = new HashMap<>();

        @Override
        public Upload presignPut(String key, String contentType, long sizeBytes, Duration ttl) {
            return new Upload("http://put/" + key, Map.of());
        }

        @Override
        public String presignGet(String key, Duration ttl) {
            return "http://get/" + key;
        }

        @Override
        public ObjectHead head(String key) {
            byte[] bytes = objects.get(key);
            if (bytes == null) {
                throw new IllegalStateException("no object " + key);
            }
            return new ObjectHead(bytes.length, Optional.of("audio/wav"));
        }

        @Override
        public byte[] readHead(String key, int maxBytes) {
            byte[] bytes = objects.get(key);
            return java.util.Arrays.copyOf(bytes, Math.min(bytes.length, maxBytes));
        }

        @Override
        public void putAudio(String key, byte[] bytes, String contentType) {}

        @Override
        public boolean audioExists(String key) {
            return false;
        }

        @Override
        public String publicAudioUrl(String key) {
            return "http://public/" + key;
        }

        @Override
        public void delete(String key) {
            objects.remove(key);
        }

        @Override
        public void deleteAudio(String key) {}
    }

    static final class Recordings implements RecordingRepository {
        final Map<UUID, Recording> byId = new HashMap<>();

        @Override
        public void insert(Recording recording) {
            byId.put(recording.id(), recording);
        }

        @Override
        public void update(Recording recording) {
            byId.put(recording.id(), recording);
        }

        @Override
        public Optional<Recording> find(UUID recordingId) {
            return Optional.ofNullable(byId.get(recordingId));
        }

        @Override
        public Optional<Recording> findByIdempotencyKey(UUID userId, UUID idempotencyKey) {
            return byId.values().stream()
                    .filter(r -> r.userId().equals(userId) && idempotencyKey.equals(r.idempotencyKey()))
                    .findFirst();
        }

        @Override
        public List<Recording> findExpiring(Instant now, int limit) {
            return byId.values().stream()
                    .filter(r -> r.expiresAt() != null && !r.expiresAt().isAfter(now) && !r.audioDeleted())
                    .limit(limit)
                    .toList();
        }

        @Override
        public List<Recording> findAbandoned(Instant before, int limit) {
            return byId.values().stream()
                    .filter(r -> r.status() == RecordingStatus.PENDING_UPLOAD
                            && r.createdAt().isBefore(before))
                    .limit(limit)
                    .toList();
        }

        @Override
        public void delete(UUID recordingId) {
            byId.remove(recordingId);
        }

        @Override
        public List<Recording> findByUser(UUID userId) {
            return byId.values().stream().filter(r -> r.userId().equals(userId)).toList();
        }

        @Override
        public List<String> deleteUser(UUID userId) {
            List<String> keys =
                    findByUser(userId).stream().map(Recording::objectKey).toList();
            byId.values().removeIf(r -> r.userId().equals(userId));
            return keys;
        }

        @Override
        public void saveTranscript(Transcript transcript) {}

        @Override
        public Optional<Transcript> findTranscript(UUID recordingId) {
            return Optional.empty();
        }

        @Override
        public void savePronunciation(PronunciationResult result) {}

        @Override
        public Optional<PronunciationResult> findPronunciation(UUID recordingId) {
            return Optional.empty();
        }
    }
}
