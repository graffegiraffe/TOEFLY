package com.toefly.speech.adapter.in.web;

import com.toefly.speech.adapter.in.web.api.InternalSpeechApi;
import com.toefly.speech.adapter.in.web.dto.InternalSynthesis;
import com.toefly.speech.adapter.in.web.dto.InternalSynthesisRequest;
import com.toefly.speech.adapter.in.web.dto.SpeechUserDataExport;
import com.toefly.speech.adapter.in.web.dto.SpeechUserDataExportRecordingsInner;
import com.toefly.speech.application.port.in.RecordingUseCase;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

/** Internal export and synthesis hooks (docs/05 §9.3.7). Synthesis is filled in a later commit. */
@RestController
public class InternalSpeechController implements InternalSpeechApi {

    private final RecordingUseCase recordings;

    public InternalSpeechController(RecordingUseCase recordings) {
        this.recordings = recordings;
    }

    @Override
    public ResponseEntity<InternalSynthesis> requestSynthesis(InternalSynthesisRequest request) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
    }

    @Override
    public ResponseEntity<SpeechUserDataExport> exportSpeechUserData(UUID userId) {
        return ResponseEntity.ok(new SpeechUserDataExport()
                .userId(userId)
                .recordings(recordings.exportUser(userId).stream()
                        .map(row -> new SpeechUserDataExportRecordingsInner()
                                .recordingId(row.recordingId())
                                .status(com.toefly.speech.adapter.in.web.dto.RecordingStatus.fromValue(row.status()))
                                .durationMs((int) row.durationMs())
                                .createdAt(OffsetDateTime.ofInstant(row.createdAt(), ZoneOffset.UTC))
                                .audioDeleted(row.audioDeleted())
                                .submissionId(row.submissionId())
                                .itemOrdinal(row.itemOrdinal())
                                .transcript(row.transcript())
                                .pronScore(row.pronScore()))
                        .toList()));
    }
}
