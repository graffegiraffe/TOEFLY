package com.toefly.speech.adapter.out.messaging;

import com.toefly.common.outbox.IntegrationEvent;
import com.toefly.common.outbox.IntegrationEventPublisher;
import com.toefly.events.speech.AssessedPhonemeV1;
import com.toefly.events.speech.AssessedWordV1;
import com.toefly.events.speech.AudioPurpose;
import com.toefly.events.speech.AudioSynthesizedV1;
import com.toefly.events.speech.PronunciationAssessedV1;
import com.toefly.events.speech.PronunciationMode;
import com.toefly.events.speech.PronunciationStatus;
import com.toefly.events.speech.TranscribedWordV1;
import com.toefly.events.speech.TranscriptionCompletedV1;
import com.toefly.speech.application.port.out.SpeechEventPublisherPort;
import com.toefly.speech.domain.recording.PronunciationResult;
import com.toefly.speech.domain.recording.Recording;
import com.toefly.speech.domain.recording.Transcript;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.apache.avro.specific.SpecificRecord;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/** Maps speech facts to Avro and writes them to the outbox (ADR-0005). */
@Component
public class OutboxSpeechEventPublisherAdapter implements SpeechEventPublisherPort {

    static final String TRANSCRIPTION_COMPLETED = "toefly.speech.transcription-completed.v1";
    static final String PRONUNCIATION_ASSESSED = "toefly.speech.pronunciation-assessed.v1";
    static final String AUDIO_SYNTHESIZED = "toefly.speech.audio-synthesized.v1";

    private final IntegrationEventPublisher publisher;
    private final Clock clock;

    public OutboxSpeechEventPublisherAdapter(IntegrationEventPublisher publisher, Clock clock) {
        this.publisher = publisher;
        this.clock = clock;
    }

    @Override
    public void transcriptionCompleted(
            Recording recording, Transcript transcript, @Nullable Integer retryAfterSeconds, Cause cause) {
        UUID eventId = UUID.randomUUID();
        Instant now = clock.instant();
        publish(
                eventId,
                TRANSCRIPTION_COMPLETED,
                "Recording",
                recording.id().toString(),
                recording.userId().toString(),
                "recordings/" + recording.id(),
                now,
                recording.userId(),
                cause,
                TranscriptionCompletedV1.newBuilder()
                        .setEventId(eventId)
                        .setOccurredAt(now)
                        .setUserId(recording.userId())
                        .setCorrelationId(cause.correlationId())
                        .setCausationId(cause.causationId())
                        .setRecordingId(recording.id())
                        .setSubmissionId(recording.submissionId())
                        .setItemOrdinal(recording.itemOrdinal())
                        .setAvailable(transcript.available())
                        .setRetryAfterSeconds(retryAfterSeconds)
                        .setText(transcript.text())
                        .setWords(transcript.words().stream()
                                .map(w -> TranscribedWordV1.newBuilder()
                                        .setW(w.w())
                                        .setStartMs((int) w.startMs())
                                        .setEndMs((int) w.endMs())
                                        .setP(w.p())
                                        .build())
                                .toList())
                        .setDurationMs((int) transcript.durationMs())
                        .setLanguage(transcript.language())
                        .setProvider(transcript.provider())
                        .setModel(transcript.model())
                        .setFallback(transcript.fallback())
                        .build());
    }

    @Override
    public void pronunciationAssessed(
            Recording recording, PronunciationResult result, @Nullable Integer retryAfterSeconds, Cause cause) {
        UUID eventId = UUID.randomUUID();
        Instant now = clock.instant();
        publish(
                eventId,
                PRONUNCIATION_ASSESSED,
                "Recording",
                recording.id().toString(),
                recording.userId().toString(),
                "recordings/" + recording.id(),
                now,
                recording.userId(),
                cause,
                PronunciationAssessedV1.newBuilder()
                        .setEventId(eventId)
                        .setOccurredAt(now)
                        .setUserId(recording.userId())
                        .setCorrelationId(cause.correlationId())
                        .setCausationId(cause.causationId())
                        .setRecordingId(recording.id())
                        .setSubmissionId(recording.submissionId())
                        .setItemOrdinal(recording.itemOrdinal())
                        .setMode(PronunciationMode.valueOf(result.mode().name()))
                        .setStatus(PronunciationStatus.valueOf(result.status().name()))
                        .setQuotaExhausted(result.quotaExhausted())
                        .setRetryAfterSeconds(retryAfterSeconds)
                        .setReferenceText(result.referenceText())
                        .setAccuracy(result.accuracy())
                        .setFluency(result.fluency())
                        .setCompleteness(result.completeness())
                        .setProsody(result.prosody())
                        .setPronScore(result.pronScore())
                        .setRecognizedText(result.recognizedText())
                        .setWords(result.words().stream()
                                .map(w -> AssessedWordV1.newBuilder()
                                        .setWord(w.word())
                                        .setAccuracy(w.accuracy())
                                        .setErrorType(w.errorType())
                                        .setOffsetMs((int) w.offsetMs())
                                        .setDurationMs((int) w.durationMs())
                                        .setPhonemes(w.phonemes().stream()
                                                .map(p -> AssessedPhonemeV1.newBuilder()
                                                        .setIpa(p.ipa())
                                                        .setScore(p.score())
                                                        .build())
                                                .toList())
                                        .build())
                                .toList())
                        .build());
    }

    @Override
    public void audioSynthesized(
            UUID requestId,
            String key,
            String audioUrl,
            long durationMs,
            String voice,
            com.toefly.speech.domain.synthesis.AudioPurpose purpose,
            boolean cached,
            @Nullable UUID itemSetId,
            @Nullable Integer itemSetVersion,
            @Nullable String payloadPath,
            Cause cause) {
        UUID eventId = UUID.randomUUID();
        Instant now = clock.instant();
        publisher.publish(new IntegrationEvent(
                eventId,
                AUDIO_SYNTHESIZED,
                "SynthesizedAudio",
                requestId.toString(),
                requestId.toString(),
                "speech-syntheses/" + requestId,
                now,
                null,
                cause.correlationId(),
                cause.causationId(),
                AudioSynthesizedV1.newBuilder()
                        .setEventId(eventId)
                        .setOccurredAt(now)
                        .setUserId(null)
                        .setCorrelationId(cause.correlationId())
                        .setCausationId(cause.causationId())
                        .setRequestId(requestId)
                        .setKey(key)
                        .setAudioUrl(audioUrl)
                        .setDurationMs((int) durationMs)
                        .setVoice(voice)
                        .setPurpose(AudioPurpose.valueOf(purpose.name()))
                        .setCached(cached)
                        .setItemSetId(itemSetId)
                        .setItemSetVersion(itemSetVersion)
                        .setPayloadPath(payloadPath)
                        .build()));
    }

    private void publish(
            UUID eventId,
            String topic,
            String aggregateType,
            String aggregateId,
            String partitionKey,
            String subject,
            Instant occurredAt,
            UUID userId,
            Cause cause,
            SpecificRecord payload) {
        publisher.publish(new IntegrationEvent(
                eventId,
                topic,
                aggregateType,
                aggregateId,
                partitionKey,
                subject,
                occurredAt,
                userId,
                cause.correlationId(),
                cause.causationId(),
                payload));
    }
}
