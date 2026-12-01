package com.toefly.speech.adapter.in.web;

import com.toefly.speech.adapter.in.web.api.RecordingsApi;
import com.toefly.speech.adapter.in.web.dto.AssessedPhoneme;
import com.toefly.speech.adapter.in.web.dto.AssessedWord;
import com.toefly.speech.adapter.in.web.dto.CreateRecordingRequest;
import com.toefly.speech.adapter.in.web.dto.PronunciationResult;
import com.toefly.speech.adapter.in.web.dto.Recording;
import com.toefly.speech.adapter.in.web.dto.RecordingStatus;
import com.toefly.speech.adapter.in.web.dto.RecordingUpload;
import com.toefly.speech.adapter.in.web.dto.TranscribedWord;
import com.toefly.speech.adapter.in.web.dto.Transcription;
import com.toefly.speech.application.port.in.RecordingUseCase;
import com.toefly.speech.application.port.in.RecordingUseCase.RecordingView;
import com.toefly.speech.application.port.in.RecordingUseCase.UploadTicket;
import java.net.URI;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class RecordingController implements RecordingsApi {

    private final RecordingUseCase recordings;
    private final CurrentUser user;

    public RecordingController(RecordingUseCase recordings, CurrentUser user) {
        this.recordings = recordings;
        this.user = user;
    }

    @Override
    public ResponseEntity<RecordingUpload> createRecording(UUID idempotencyKey, CreateRecordingRequest request) {
        UploadTicket ticket = recordings.create(
                user.id(),
                idempotencyKey,
                request.getContentType().getValue(),
                request.getSizeBytes().longValue(),
                request.getDurationMs().longValue());
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(new RecordingUpload()
                        .recordingId(ticket.recording().id())
                        .uploadUrl(URI.create(ticket.uploadUrl()))
                        .uploadHeaders(ticket.uploadHeaders())
                        .expiresAt(OffsetDateTime.ofInstant(ticket.expiresAt(), ZoneOffset.UTC)));
    }

    @Override
    public ResponseEntity<Recording> completeRecordingUpload(UUID recordingId) {
        return ResponseEntity.ok(toDto(recordings.completeUpload(user.id(), recordingId), null, null));
    }

    @Override
    public ResponseEntity<Recording> getRecording(UUID recordingId) {
        RecordingView view = recordings.get(user.id(), recordingId);
        return ResponseEntity.ok(toDto(
                view.recording(),
                view.audioUrl().orElse(null),
                view.audioUrlExpiresAt()
                        .map(at -> OffsetDateTime.ofInstant(at, ZoneOffset.UTC))
                        .orElse(null)));
    }

    @Override
    public ResponseEntity<Transcription> getLatestTranscription(UUID recordingId) {
        var transcript = recordings.latestTranscript(user.id(), recordingId);
        return ResponseEntity.ok(new Transcription()
                .recordingId(transcript.recordingId())
                .available(transcript.available())
                .text(transcript.text())
                .words(transcript.words().stream()
                        .map(w -> new TranscribedWord()
                                .w(w.w())
                                .startMs((int) w.startMs())
                                .endMs((int) w.endMs())
                                .p(w.p()))
                        .toList())
                .durationMs((int) transcript.durationMs())
                .language(transcript.language())
                .provider(transcript.provider())
                .model(transcript.model())
                .fallback(transcript.fallback()));
    }

    @Override
    public ResponseEntity<PronunciationResult> getLatestPronunciationAssessment(UUID recordingId) {
        var result = recordings.latestPronunciation(user.id(), recordingId);
        return ResponseEntity.ok(new PronunciationResult()
                .recordingId(result.recordingId())
                .mode(PronunciationResult.ModeEnum.fromValue(result.mode().name()))
                .status(PronunciationResult.StatusEnum.fromValue(result.status().name()))
                .quotaExhausted(result.quotaExhausted())
                .referenceText(result.referenceText())
                .accuracy(result.accuracy())
                .fluency(result.fluency())
                .completeness(result.completeness())
                .prosody(result.prosody())
                .pronScore(result.pronScore())
                .recognizedText(result.recognizedText())
                .words(result.words().stream()
                        .map(w -> new AssessedWord()
                                .word(w.word())
                                .accuracy(w.accuracy())
                                .errorType(w.errorType())
                                .offsetMs((int) w.offsetMs())
                                .durationMs((int) w.durationMs())
                                .phonemes(w.phonemes().stream()
                                        .map(p -> new AssessedPhoneme()
                                                .ipa(p.ipa())
                                                .score(p.score()))
                                        .toList()))
                        .toList()));
    }

    private static Recording toDto(
            com.toefly.speech.domain.recording.Recording recording, String audioUrl, OffsetDateTime audioUrlExpiresAt) {
        return new Recording()
                .recordingId(recording.id())
                .status(RecordingStatus.fromValue(recording.status().name()))
                .contentType(recording.contentType())
                .sizeBytes((int) recording.sizeBytes())
                .durationMs((int) recording.durationMs())
                .audioUrl(audioUrl == null ? null : URI.create(audioUrl))
                .audioUrlExpiresAt(audioUrlExpiresAt)
                .audioDeleted(recording.audioDeleted())
                .createdAt(OffsetDateTime.ofInstant(recording.createdAt(), ZoneOffset.UTC))
                .expiresAt(OffsetDateTime.ofInstant(recording.expiresAt(), ZoneOffset.UTC));
    }
}
