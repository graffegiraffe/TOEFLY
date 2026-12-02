package com.toefly.speech.application.service;

import com.toefly.speech.application.port.in.ProcessSpeakingEvaluationUseCase;
import com.toefly.speech.application.port.out.AiSpeechPort;
import com.toefly.speech.application.port.out.AiSpeechPort.QuotaExhaustedException;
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
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Sequential STT and pronunciation for a Speaking submission (docs/04 §5.5, docs/06 §5.5.4). Azure F0 allows one
 * concurrent pronunciation request, so recordings are handled one by one; AI runs outside the transaction, writes run
 * once through {@code commitOnce}.
 */
@Service
public class ProcessSpeakingEvaluationService implements ProcessSpeakingEvaluationUseCase {

    private static final Logger log = LoggerFactory.getLogger(ProcessSpeakingEvaluationService.class);
    private static final String FEATURE = "speaking-evaluation";

    private final RecordingRepository recordings;
    private final ObjectStoragePort storage;
    private final AiSpeechPort ai;
    private final SpeechEventPublisherPort events;

    public ProcessSpeakingEvaluationService(
            RecordingRepository recordings,
            ObjectStoragePort storage,
            AiSpeechPort ai,
            SpeechEventPublisherPort events) {
        this.recordings = recordings;
        this.storage = storage;
        this.ai = ai;
        this.events = events;
    }

    @Override
    public void process(
            UUID userId,
            UUID submissionId,
            String taskType,
            List<UUID> recordingIds,
            List<Integer> itemOrdinals,
            List<String> referenceTexts,
            Cause cause,
            Predicate<Runnable> commitOnce) {
        boolean scripted = "LISTEN_AND_REPEAT".equals(taskType);
        PronunciationMode mode = scripted ? PronunciationMode.SCRIPTED : PronunciationMode.UNSCRIPTED;
        List<Outcome> outcomes = new ArrayList<>(recordingIds.size());
        for (int i = 0; i < recordingIds.size(); i++) {
            UUID recordingId = recordingIds.get(i);
            Integer ordinal = i < itemOrdinals.size() ? itemOrdinals.get(i) : null;
            String reference = scripted && i < referenceTexts.size() ? referenceTexts.get(i) : null;
            outcomes.add(processOne(userId, submissionId, recordingId, ordinal, mode, reference));
        }
        commitOnce.test(() -> {
            for (Outcome outcome : outcomes) {
                apply(outcome, cause);
            }
        });
    }

    private Outcome processOne(
            UUID userId,
            UUID submissionId,
            UUID recordingId,
            @Nullable Integer ordinal,
            PronunciationMode mode,
            @Nullable String reference) {
        Recording loaded = recordings.find(recordingId).orElse(null);
        if (loaded == null || !loaded.ownedBy(userId) || !loaded.playable()) {
            Recording stub = stub(userId, recordingId, submissionId, ordinal);
            return Outcome.eventsOnly(
                    stub,
                    Transcript.silent(recordingId, 0, "en"),
                    PronunciationResult.unavailable(recordingId, mode, reference, false),
                    null,
                    null);
        }
        if (recordings.findTranscript(recordingId).isPresent()
                && recordings
                        .findPronunciation(recordingId)
                        .filter(PronunciationResult::reusable)
                        .isPresent()) {
            return Outcome.alreadyDone();
        }

        String audioUrl = storage.presignGet(loaded.objectKey(), Recording.LISTEN_WINDOW);

        Transcript transcript = null;
        Integer transcriptRetry = null;
        try {
            transcript =
                    withId(ai.transcribe(audioUrl, userId, FEATURE).transcript(), recordingId, loaded.durationMs());
        } catch (UnavailableException whisperDown) {
            log.warn("Transcription of {} unavailable: {}", recordingId, whisperDown.getMessage());
            transcriptRetry = seconds(whisperDown.retryAfter());
        }

        PronunciationResult pronunciation;
        Integer pronunciationRetry = null;
        try {
            pronunciation = withRecording(
                    ai.assess(audioUrl, mode, reference, "en-US", userId, FEATURE)
                            .result(),
                    recordingId);
        } catch (QuotaExhaustedException quota) {
            pronunciation = PronunciationResult.unavailable(recordingId, mode, reference, true);
            pronunciationRetry = seconds(quota.retryAfter());
        } catch (UnavailableException unavailable) {
            log.warn("Pronunciation of {} unavailable: {}", recordingId, unavailable.getMessage());
            pronunciation = PronunciationResult.unavailable(recordingId, mode, reference, false);
            pronunciationRetry = seconds(unavailable.retryAfter());
        }

        if (transcript == null) {
            if (pronunciation.status() == PronunciationStatus.ASSESSED && pronunciation.recognizedText() != null) {
                transcript = Transcript.fromPronunciation(pronunciation, loaded.durationMs(), "en");
                transcriptRetry = null;
            } else {
                transcript = Transcript.unavailable(recordingId, loaded.durationMs(), "en");
            }
        }

        return Outcome.withPersist(
                loaded.processed(submissionId, ordinal),
                transcript,
                pronunciation,
                transcriptRetry,
                pronunciationRetry);
    }

    private void apply(Outcome outcome, Cause cause) {
        if (outcome.noop()) {
            return;
        }
        if (outcome.write()) {
            recordings.update(outcome.recording());
            recordings.saveTranscript(outcome.transcript());
            recordings.savePronunciation(outcome.pronunciation());
        }
        events.transcriptionCompleted(outcome.recording(), outcome.transcript(), outcome.transcriptRetry(), cause);
        events.pronunciationAssessed(outcome.recording(), outcome.pronunciation(), outcome.pronunciationRetry(), cause);
    }

    private static Recording stub(UUID userId, UUID recordingId, UUID submissionId, @Nullable Integer ordinal) {
        return new Recording(
                recordingId,
                userId,
                recordingId,
                RecordingStatus.UPLOADED,
                Recording.objectKey(userId, recordingId),
                Recording.CONTENT_TYPE,
                0,
                0,
                submissionId,
                ordinal,
                true,
                Instant.EPOCH,
                null,
                Instant.EPOCH);
    }

    private static Transcript withId(Transcript transcript, UUID recordingId, long fallbackDurationMs) {
        return new Transcript(
                recordingId,
                transcript.available(),
                transcript.text(),
                transcript.words(),
                transcript.durationMs() > 0 ? transcript.durationMs() : fallbackDurationMs,
                transcript.language(),
                transcript.provider(),
                transcript.model(),
                transcript.fallback());
    }

    private static PronunciationResult withRecording(PronunciationResult result, UUID recordingId) {
        return new PronunciationResult(
                recordingId,
                result.mode(),
                result.status(),
                result.quotaExhausted(),
                result.referenceText(),
                result.accuracy(),
                result.fluency(),
                result.completeness(),
                result.prosody(),
                result.pronScore(),
                result.recognizedText(),
                result.words());
    }

    private static @Nullable Integer seconds(@Nullable Duration duration) {
        return duration == null ? null : (int) Math.min(Integer.MAX_VALUE, duration.toSeconds());
    }

    private record Outcome(
            boolean noop,
            boolean write,
            @Nullable Recording recording,
            @Nullable Transcript transcript,
            @Nullable PronunciationResult pronunciation,
            @Nullable Integer transcriptRetry,
            @Nullable Integer pronunciationRetry) {

        static Outcome alreadyDone() {
            return new Outcome(true, false, null, null, null, null, null);
        }

        static Outcome eventsOnly(
                Recording recording,
                Transcript transcript,
                PronunciationResult pronunciation,
                @Nullable Integer transcriptRetry,
                @Nullable Integer pronunciationRetry) {
            return new Outcome(false, false, recording, transcript, pronunciation, transcriptRetry, pronunciationRetry);
        }

        static Outcome withPersist(
                Recording recording,
                Transcript transcript,
                PronunciationResult pronunciation,
                @Nullable Integer transcriptRetry,
                @Nullable Integer pronunciationRetry) {
            return new Outcome(false, true, recording, transcript, pronunciation, transcriptRetry, pronunciationRetry);
        }
    }
}
