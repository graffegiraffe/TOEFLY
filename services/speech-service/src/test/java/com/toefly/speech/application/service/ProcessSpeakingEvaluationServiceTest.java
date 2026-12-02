package com.toefly.speech.application.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.toefly.speech.application.port.out.AiSpeechPort;
import com.toefly.speech.application.port.out.AiSpeechPort.PronunciationOutcome;
import com.toefly.speech.application.port.out.AiSpeechPort.QuotaExhaustedException;
import com.toefly.speech.application.port.out.AiSpeechPort.TranscriptResult;
import com.toefly.speech.application.port.out.AiSpeechPort.UnavailableException;
import com.toefly.speech.application.port.out.ObjectStoragePort;
import com.toefly.speech.application.port.out.RecordingRepository;
import com.toefly.speech.application.port.out.SpeechEventPublisherPort;
import com.toefly.speech.application.port.out.SpeechEventPublisherPort.Cause;
import com.toefly.speech.domain.recording.PronunciationMode;
import com.toefly.speech.domain.recording.PronunciationResult;
import com.toefly.speech.domain.recording.PronunciationStatus;
import com.toefly.speech.domain.recording.Recording;
import com.toefly.speech.domain.recording.RecordingStatus;
import com.toefly.speech.domain.recording.Transcript;
import com.toefly.speech.domain.recording.WavHeader;
import com.toefly.speech.domain.synthesis.AudioPurpose;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ProcessSpeakingEvaluationServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-01T12:00:00Z");
    private static final Predicate<Runnable> ONCE = effect -> {
        effect.run();
        return true;
    };

    private final FakeRecordings recordings = new FakeRecordings();
    private final FakeStorage storage = new FakeStorage();
    private final FakeAi ai = new FakeAi();
    private final FakeEvents events = new FakeEvents();
    private final ProcessSpeakingEvaluationService service =
            new ProcessSpeakingEvaluationService(recordings, storage, ai, events);

    @Test
    @DisplayName("AC-31.04.1 Whisper then Azure publish both facts for a playable recording")
    void happyPathPublishesBoth() {
        UUID user = UUID.randomUUID();
        UUID submission = UUID.randomUUID();
        Recording recording = uploaded(user);
        recordings.insert(recording);
        ai.transcript = new Transcript(
                recording.id(),
                true,
                "hello tables",
                List.of(),
                recording.durationMs(),
                "en",
                "GROQ",
                "whisper",
                false);
        ai.pronunciation = assessed(recording.id(), "The tables are ready.");

        service.process(
                user,
                submission,
                "LISTEN_AND_REPEAT",
                List.of(recording.id()),
                List.of(1),
                List.of("The tables are ready."),
                Cause.none(),
                ONCE);

        assertThat(ai.transcribeCalls).isEqualTo(1);
        assertThat(ai.assessCalls).isEqualTo(1);
        assertThat(events.transcriptions).hasSize(1);
        assertThat(events.pronunciations).hasSize(1);
        assertThat(events.transcriptions.getFirst().available()).isTrue();
        assertThat(events.pronunciations.getFirst().status()).isEqualTo(PronunciationStatus.ASSESSED);
        assertThat(recordings.find(recording.id()).orElseThrow().status()).isEqualTo(RecordingStatus.PROCESSED);
        assertThat(recordings.find(recording.id()).orElseThrow().itemOrdinal()).isEqualTo(1);
    }

    @Test
    @DisplayName("AC-31.04.2 quota exhaustion marks pronunciation UNAVAILABLE with quotaExhausted")
    void quotaExhaustedStillTriesWhisper() {
        UUID user = UUID.randomUUID();
        Recording recording = uploaded(user);
        recordings.insert(recording);
        ai.transcript = new Transcript(
                recording.id(), true, "hello", List.of(), recording.durationMs(), "en", "GROQ", "whisper", false);
        ai.quota = true;

        service.process(
                user,
                UUID.randomUUID(),
                "TAKE_AN_INTERVIEW",
                List.of(recording.id()),
                List.of(0),
                List.of(),
                Cause.none(),
                ONCE);

        assertThat(events.pronunciations.getFirst().quotaExhausted()).isTrue();
        assertThat(events.pronunciations.getFirst().status()).isEqualTo(PronunciationStatus.UNAVAILABLE);
        assertThat(events.transcriptions.getFirst().available()).isTrue();
        assertThat(events.pronunciationRetries.getFirst()).isEqualTo(3600);
    }

    @Test
    @DisplayName("AC-31.04.3 Whisper down falls back to Azure recognizedText")
    void whisperDownUsesAzureText() {
        UUID user = UUID.randomUUID();
        Recording recording = uploaded(user);
        recordings.insert(recording);
        ai.whisperDown = true;
        ai.pronunciation = assessed(recording.id(), "from azure");

        service.process(
                user,
                UUID.randomUUID(),
                "LISTEN_AND_REPEAT",
                List.of(recording.id()),
                List.of(0),
                List.of("from azure"),
                Cause.none(),
                ONCE);

        assertThat(events.transcriptions.getFirst().fallback()).isTrue();
        assertThat(events.transcriptions.getFirst().text()).isEqualTo("from azure");
        assertThat(events.pronunciations.getFirst().status()).isEqualTo(PronunciationStatus.ASSESSED);
    }

    @Test
    @DisplayName("AC-31.04.4 both recognizers down publish available=false")
    void bothDown() {
        UUID user = UUID.randomUUID();
        Recording recording = uploaded(user);
        recordings.insert(recording);
        ai.whisperDown = true;
        ai.azureDown = true;

        service.process(
                user,
                UUID.randomUUID(),
                "TAKE_AN_INTERVIEW",
                List.of(recording.id()),
                List.of(),
                List.of(),
                Cause.none(),
                ONCE);

        assertThat(events.transcriptions.getFirst().available()).isFalse();
        assertThat(events.pronunciations.getFirst().status()).isEqualTo(PronunciationStatus.UNAVAILABLE);
        assertThat(events.pronunciations.getFirst().quotaExhausted()).isFalse();
    }

    @Test
    @DisplayName("AC-31.04.5 missing recording still emits silent transcript and UNAVAILABLE pronunciation")
    void missingRecordingEmitsStubEvents() {
        UUID user = UUID.randomUUID();
        UUID missing = UUID.randomUUID();

        service.process(
                user,
                UUID.randomUUID(),
                "LISTEN_AND_REPEAT",
                List.of(missing),
                List.of(2),
                List.of("ref"),
                Cause.none(),
                ONCE);

        assertThat(ai.transcribeCalls).isZero();
        assertThat(events.transcriptions.getFirst().available()).isTrue();
        assertThat(events.transcriptions.getFirst().text()).isEmpty();
        assertThat(events.pronunciations.getFirst().status()).isEqualTo(PronunciationStatus.UNAVAILABLE);
        assertThat(recordings.find(missing)).isEmpty();
    }

    @Test
    @DisplayName("INV-SPC-03 a reusable pronunciation skips AI and writes nothing")
    void reusableSkipsAi() {
        UUID user = UUID.randomUUID();
        Recording recording = uploaded(user).processed(UUID.randomUUID(), 0);
        recordings.insert(recording);
        recordings.saveTranscript(new Transcript(
                recording.id(), true, "done", List.of(), recording.durationMs(), "en", "GROQ", "w", false));
        recordings.savePronunciation(assessed(recording.id(), "done"));

        service.process(
                user,
                recording.submissionId(),
                "LISTEN_AND_REPEAT",
                List.of(recording.id()),
                List.of(0),
                List.of("done"),
                Cause.none(),
                ONCE);

        assertThat(ai.transcribeCalls).isZero();
        assertThat(ai.assessCalls).isZero();
        assertThat(events.transcriptions).isEmpty();
        assertThat(events.pronunciations).isEmpty();
    }

    private static Recording uploaded(UUID user) {
        return Recording.start(UUID.randomUUID(), user, UUID.randomUUID(), "audio/wav", 1000, 500, NOW)
                .uploaded(1000, new WavHeader(16_000, 1, 16, 32_000, 44), NOW);
    }

    private static PronunciationResult assessed(UUID recordingId, String text) {
        return new PronunciationResult(
                recordingId,
                PronunciationMode.SCRIPTED,
                PronunciationStatus.ASSESSED,
                false,
                text,
                90.0,
                91.0,
                100.0,
                80.0,
                88.0,
                text,
                List.of());
    }

    private static final class FakeRecordings implements RecordingRepository {
        private final Map<UUID, Recording> byId = new HashMap<>();
        private final Map<UUID, Transcript> transcripts = new HashMap<>();
        private final Map<UUID, PronunciationResult> pronunciations = new HashMap<>();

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
            return Optional.empty();
        }

        @Override
        public List<Recording> findExpiring(Instant now, int limit) {
            return List.of();
        }

        @Override
        public List<Recording> findAbandoned(Instant before, int limit) {
            return List.of();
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
            return List.of();
        }

        @Override
        public void saveTranscript(Transcript transcript) {
            transcripts.put(transcript.recordingId(), transcript);
        }

        @Override
        public Optional<Transcript> findTranscript(UUID recordingId) {
            return Optional.ofNullable(transcripts.get(recordingId));
        }

        @Override
        public void savePronunciation(PronunciationResult result) {
            pronunciations.put(result.recordingId(), result);
        }

        @Override
        public Optional<PronunciationResult> findPronunciation(UUID recordingId) {
            return Optional.ofNullable(pronunciations.get(recordingId));
        }
    }

    private static final class FakeStorage implements ObjectStoragePort {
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
            return new ObjectHead(0, Optional.empty());
        }

        @Override
        public byte[] readHead(String key, int maxBytes) {
            return new byte[0];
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
        public void delete(String key) {}

        @Override
        public void deleteAudio(String key) {}
    }

    private static final class FakeAi implements AiSpeechPort {
        @Nullable
        Transcript transcript;

        @Nullable
        PronunciationResult pronunciation;

        boolean whisperDown;
        boolean azureDown;
        boolean quota;
        int transcribeCalls;
        int assessCalls;

        @Override
        public TranscriptResult transcribe(String audioUrl, @Nullable UUID userId, @Nullable String feature) {
            transcribeCalls++;
            if (whisperDown) {
                throw new UnavailableException("whisper down", Duration.ofSeconds(30), null);
            }
            return new TranscriptResult(transcript, "GROQ", "whisper");
        }

        @Override
        public PronunciationOutcome assess(
                String audioUrl,
                PronunciationMode mode,
                @Nullable String referenceText,
                String locale,
                @Nullable UUID userId,
                @Nullable String feature) {
            assessCalls++;
            if (quota) {
                throw new QuotaExhaustedException("quota", Duration.ofHours(1));
            }
            if (azureDown) {
                throw new UnavailableException("azure down", null, null);
            }
            return new PronunciationOutcome(pronunciation);
        }

        @Override
        public SynthesisResult synthesize(String ssml, String voice, @Nullable UUID userId) {
            return new SynthesisResult(new byte[0], false, voice);
        }
    }

    private static final class FakeEvents implements SpeechEventPublisherPort {
        final List<Transcript> transcriptions = new ArrayList<>();
        final List<PronunciationResult> pronunciations = new ArrayList<>();
        final List<Integer> pronunciationRetries = new ArrayList<>();

        @Override
        public void transcriptionCompleted(
                Recording recording, Transcript transcript, @Nullable Integer retryAfterSeconds, Cause cause) {
            transcriptions.add(transcript);
        }

        @Override
        public void pronunciationAssessed(
                Recording recording, PronunciationResult result, @Nullable Integer retryAfterSeconds, Cause cause) {
            pronunciations.add(result);
            pronunciationRetries.add(retryAfterSeconds == null ? -1 : retryAfterSeconds);
        }

        @Override
        public void audioSynthesized(
                UUID requestId,
                String key,
                String audioUrl,
                long durationMs,
                String voice,
                AudioPurpose purpose,
                boolean cached,
                @Nullable UUID itemSetId,
                @Nullable Integer itemSetVersion,
                @Nullable String payloadPath,
                Cause cause) {}
    }
}
