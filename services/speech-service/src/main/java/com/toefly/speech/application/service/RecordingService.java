package com.toefly.speech.application.service;

import com.toefly.speech.application.port.in.ConsentRequiredException;
import com.toefly.speech.application.port.in.EntitlementRequiredException;
import com.toefly.speech.application.port.in.NotFoundException;
import com.toefly.speech.application.port.in.RecordingUseCase;
import com.toefly.speech.application.port.out.AccessRepository;
import com.toefly.speech.application.port.out.ObjectStoragePort;
import com.toefly.speech.application.port.out.RecordingRepository;
import com.toefly.speech.domain.recording.PronunciationResult;
import com.toefly.speech.domain.recording.Recording;
import com.toefly.speech.domain.recording.RecordingRejectedException;
import com.toefly.speech.domain.recording.RecordingRejectedException.Reason;
import com.toefly.speech.domain.recording.RecordingStatus;
import com.toefly.speech.domain.recording.Transcript;
import com.toefly.speech.domain.recording.WavHeader;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;

/** Recordings of Speaking answers: consent, entitlement, WAV check and 90-day cleanup. */
@Service
public class RecordingService implements RecordingUseCase {

    static final String SPEAKING = "SPEAKING";
    static final int HEADER_BYTES = 12 * 1024;

    private final RecordingRepository recordings;
    private final AccessRepository access;
    private final ObjectStoragePort storage;
    private final Transactions transactions;
    private final Clock clock;

    public RecordingService(
            RecordingRepository recordings,
            AccessRepository access,
            ObjectStoragePort storage,
            Transactions transactions,
            Clock clock) {
        this.recordings = recordings;
        this.access = access;
        this.storage = storage;
        this.transactions = transactions;
        this.clock = clock;
    }

    @Override
    public UploadTicket create(UUID userId, UUID idempotencyKey, String contentType, long sizeBytes, long durationMs) {
        requireAccess(userId);
        Instant now = clock.instant();
        return transactions.once(() -> {
            Optional<Recording> existing = recordings.findByIdempotencyKey(userId, idempotencyKey);
            Recording recording = existing.orElseGet(() -> {
                Recording created = Recording.start(
                        UUID.randomUUID(), userId, idempotencyKey, contentType, sizeBytes, durationMs, now);
                recordings.insert(created);
                return created;
            });
            if (recording.status() != RecordingStatus.PENDING_UPLOAD) {
                throw new RecordingRejectedException(Reason.NOT_UPLOADED, "this recording was already uploaded");
            }
            Instant expires = now.plus(Recording.UPLOAD_WINDOW);
            var upload = storage.presignPut(
                    recording.objectKey(), recording.contentType(), recording.sizeBytes(), Recording.UPLOAD_WINDOW);
            return new UploadTicket(recording, upload.url(), upload.headers(), expires);
        });
    }

    @Override
    public Recording completeUpload(UUID userId, UUID recordingId) {
        Recording pending = owned(userId, recordingId);
        if (pending.status() != RecordingStatus.PENDING_UPLOAD) {
            return pending;
        }
        ObjectStoragePort.ObjectHead head;
        try {
            head = storage.head(pending.objectKey());
        } catch (RuntimeException missing) {
            throw new RecordingRejectedException(Reason.NOT_UPLOADED, "the recording was not uploaded");
        }
        byte[] bytes;
        try {
            bytes = storage.readHead(pending.objectKey(), HEADER_BYTES);
        } catch (RuntimeException failure) {
            throw new RecordingRejectedException(Reason.NOT_UPLOADED, "the recording was not uploaded");
        }
        WavHeader header;
        try {
            header = WavHeader.parse(bytes, head.sizeBytes());
            Recording uploaded = pending.uploaded(head.sizeBytes(), header, clock.instant());
            return transactions.once(() -> {
                recordings.update(uploaded);
                return uploaded;
            });
        } catch (RecordingRejectedException rejected) {
            storage.delete(pending.objectKey());
            throw rejected;
        }
    }

    @Override
    public RecordingView get(UUID userId, UUID recordingId) {
        Recording recording = owned(userId, recordingId);
        if (recording.audioDeleted()) {
            throw new RecordingRejectedException(Reason.DELETED, "the audio of this recording was deleted");
        }
        if (!recording.playable()) {
            return new RecordingView(recording, Optional.empty(), Optional.empty());
        }
        Instant expires = clock.instant().plus(Recording.LISTEN_WINDOW);
        return new RecordingView(
                recording,
                Optional.of(storage.presignGet(recording.objectKey(), Recording.LISTEN_WINDOW)),
                Optional.of(expires));
    }

    @Override
    public Transcript latestTranscript(UUID userId, UUID recordingId) {
        owned(userId, recordingId);
        return recordings.findTranscript(recordingId).orElseThrow(() -> new NotFoundException("no transcription yet"));
    }

    @Override
    public PronunciationResult latestPronunciation(UUID userId, UUID recordingId) {
        owned(userId, recordingId);
        return recordings
                .findPronunciation(recordingId)
                .orElseThrow(() -> new NotFoundException("no pronunciation result yet"));
    }

    @Override
    public int expireDue(Instant now, int limit) {
        List<Recording> due = recordings.findExpiring(now, limit);
        int done = 0;
        for (Recording recording : due) {
            storage.delete(recording.objectKey());
            transactions.run(() -> recordings.update(recording.expired()));
            done++;
        }
        return done;
    }

    @Override
    public int purgeAbandoned(Instant before, int limit) {
        List<Recording> abandoned = recordings.findAbandoned(before, limit);
        int done = 0;
        for (Recording recording : abandoned) {
            storage.delete(recording.objectKey());
            transactions.run(() -> recordings.delete(recording.id()));
            done++;
        }
        return done;
    }

    @Override
    public List<ExportRow> exportUser(UUID userId) {
        List<ExportRow> rows = new ArrayList<>();
        for (Recording recording : recordings.findByUser(userId)) {
            String text = recordings
                    .findTranscript(recording.id())
                    .map(Transcript::text)
                    .orElse(null);
            Double score = recordings
                    .findPronunciation(recording.id())
                    .map(PronunciationResult::pronScore)
                    .orElse(null);
            rows.add(new ExportRow(
                    recording.id(),
                    recording.status().name(),
                    recording.durationMs(),
                    recording.createdAt(),
                    recording.audioDeleted(),
                    recording.submissionId(),
                    recording.itemOrdinal(),
                    text,
                    score));
        }
        return rows;
    }

    @Override
    public void deleteUser(UUID userId) {
        List<String> keys = transactions.once(() -> recordings.deleteUser(userId));
        for (String key : keys) {
            storage.delete(key);
        }
        access.deleteUser(userId);
    }

    private void requireAccess(UUID userId) {
        if (!access.voiceConsent(userId)) {
            throw new ConsentRequiredException();
        }
        if (!access.entitled(userId, SPEAKING)) {
            throw new EntitlementRequiredException();
        }
    }

    private Recording owned(UUID userId, UUID recordingId) {
        Recording recording =
                recordings.find(recordingId).orElseThrow(() -> new NotFoundException("no such recording"));
        if (!recording.ownedBy(userId)) {
            throw new NotFoundException("no such recording");
        }
        return recording;
    }
}
