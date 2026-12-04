package com.toefly.speech.adapter.out.persistence;

import com.toefly.speech.application.port.out.RecordingRepository;
import com.toefly.speech.domain.recording.PronunciationMode;
import com.toefly.speech.domain.recording.PronunciationResult;
import com.toefly.speech.domain.recording.PronunciationStatus;
import com.toefly.speech.domain.recording.Recording;
import com.toefly.speech.domain.recording.RecordingStatus;
import com.toefly.speech.domain.recording.Transcript;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

@Component
public class JdbcRecordingRepositoryAdapter implements RecordingRepository {

    private static final TypeReference<List<Transcript.Word>> WORDS = new TypeReference<>() {};
    private static final TypeReference<List<PronunciationResult.AssessedWord>> ASSESSED = new TypeReference<>() {};

    private final JdbcClient jdbc;
    private final JsonMapper json;

    public JdbcRecordingRepositoryAdapter(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Override
    public void insert(Recording recording) {
        jdbc.sql("""
                        INSERT INTO recording (id, user_id, idempotency_key, status, object_key, content_type, size_bytes,
                            duration_ms, submission_id, item_ordinal, audio_deleted, created_at, uploaded_at, expires_at)
                        VALUES (:id, :userId, :idem, :status, :key, :type, :size, :duration, :submission, :ordinal,
                            :deleted, :created, :uploaded, :expires)
                        """)
                .param("id", recording.id())
                .param("userId", recording.userId())
                .param("idem", recording.idempotencyKey())
                .param("status", recording.status().name())
                .param("key", recording.objectKey())
                .param("type", recording.contentType())
                .param("size", recording.sizeBytes())
                .param("duration", recording.durationMs())
                .param("submission", recording.submissionId())
                .param("ordinal", recording.itemOrdinal())
                .param("deleted", recording.audioDeleted())
                .param("created", timestamp(recording.createdAt()))
                .param("uploaded", timestamp(recording.uploadedAt()))
                .param("expires", timestamp(recording.expiresAt()))
                .update();
    }

    @Override
    public void update(Recording recording) {
        jdbc.sql("""
                        UPDATE recording SET status = :status, size_bytes = :size, duration_ms = :duration,
                            submission_id = :submission, item_ordinal = :ordinal, audio_deleted = :deleted,
                            uploaded_at = :uploaded, expires_at = :expires
                        WHERE id = :id
                        """)
                .param("status", recording.status().name())
                .param("size", recording.sizeBytes())
                .param("duration", recording.durationMs())
                .param("submission", recording.submissionId())
                .param("ordinal", recording.itemOrdinal())
                .param("deleted", recording.audioDeleted())
                .param("uploaded", timestamp(recording.uploadedAt()))
                .param("expires", timestamp(recording.expiresAt()))
                .param("id", recording.id())
                .update();
    }

    @Override
    public Optional<Recording> find(UUID recordingId) {
        return jdbc.sql("SELECT * FROM recording WHERE id = :id")
                .param("id", recordingId)
                .query(this::recording)
                .optional();
    }

    @Override
    public Optional<Recording> findByIdempotencyKey(UUID userId, UUID idempotencyKey) {
        return jdbc.sql("SELECT * FROM recording WHERE user_id = :u AND idempotency_key = :k")
                .param("u", userId)
                .param("k", idempotencyKey)
                .query(this::recording)
                .optional();
    }

    @Override
    public List<Recording> findExpiring(Instant now, int limit) {
        return jdbc.sql("""
                        SELECT * FROM recording
                        WHERE expires_at <= :now AND NOT audio_deleted
                        ORDER BY expires_at
                        LIMIT :limit
                        """)
                .param("now", timestamp(now))
                .param("limit", limit)
                .query(this::recording)
                .list();
    }

    @Override
    public List<Recording> findAbandoned(Instant before, int limit) {
        return jdbc.sql("""
                        SELECT * FROM recording
                        WHERE status = 'PENDING_UPLOAD' AND created_at < :before
                        ORDER BY created_at
                        LIMIT :limit
                        """)
                .param("before", timestamp(before))
                .param("limit", limit)
                .query(this::recording)
                .list();
    }

    @Override
    public void delete(UUID recordingId) {
        jdbc.sql("DELETE FROM recording WHERE id = :id")
                .param("id", recordingId)
                .update();
    }

    @Override
    public List<Recording> findByUser(UUID userId) {
        return jdbc.sql("SELECT * FROM recording WHERE user_id = :u ORDER BY created_at")
                .param("u", userId)
                .query(this::recording)
                .list();
    }

    @Override
    public List<String> deleteUser(UUID userId) {
        List<String> keys = jdbc.sql("SELECT object_key FROM recording WHERE user_id = :u AND NOT audio_deleted")
                .param("u", userId)
                .query(String.class)
                .list();
        jdbc.sql("DELETE FROM recording WHERE user_id = :u").param("u", userId).update();
        return keys;
    }

    @Override
    public void saveTranscript(Transcript transcript) {
        jdbc.sql("""
                        INSERT INTO transcription (recording_id, available, text, words, duration_ms, language, provider,
                            model, fallback, created_at)
                        VALUES (:id, :available, :text, :words::jsonb, :duration, :language, :provider, :model, :fallback, now())
                        ON CONFLICT (recording_id) DO UPDATE SET
                            available = EXCLUDED.available, text = EXCLUDED.text, words = EXCLUDED.words,
                            duration_ms = EXCLUDED.duration_ms, language = EXCLUDED.language, provider = EXCLUDED.provider,
                            model = EXCLUDED.model, fallback = EXCLUDED.fallback, created_at = EXCLUDED.created_at
                        """)
                .param("id", transcript.recordingId())
                .param("available", transcript.available())
                .param("text", transcript.text())
                .param("words", json.writeValueAsString(transcript.words()))
                .param("duration", transcript.durationMs())
                .param("language", transcript.language())
                .param("provider", transcript.provider())
                .param("model", transcript.model())
                .param("fallback", transcript.fallback())
                .update();
    }

    @Override
    public Optional<Transcript> findTranscript(UUID recordingId) {
        return jdbc.sql("SELECT * FROM transcription WHERE recording_id = :id")
                .param("id", recordingId)
                .query((rs, row) -> new Transcript(
                        (UUID) rs.getObject("recording_id"),
                        rs.getBoolean("available"),
                        rs.getString("text"),
                        json.readValue(rs.getString("words"), WORDS),
                        rs.getLong("duration_ms"),
                        rs.getString("language"),
                        rs.getString("provider"),
                        rs.getString("model"),
                        rs.getBoolean("fallback")))
                .optional();
    }

    @Override
    public void savePronunciation(PronunciationResult result) {
        jdbc.sql("""
                        INSERT INTO pronunciation_result (recording_id, mode, status, quota_exhausted, reference_text,
                            accuracy, fluency, completeness, prosody, pron_score, recognized_text, words, created_at)
                        VALUES (:id, :mode, :status, :quota, :reference, :accuracy, :fluency, :completeness, :prosody,
                            :pron, :recognized, :words::jsonb, now())
                        ON CONFLICT (recording_id) DO UPDATE SET
                            mode = EXCLUDED.mode, status = EXCLUDED.status, quota_exhausted = EXCLUDED.quota_exhausted,
                            reference_text = EXCLUDED.reference_text, accuracy = EXCLUDED.accuracy,
                            fluency = EXCLUDED.fluency, completeness = EXCLUDED.completeness, prosody = EXCLUDED.prosody,
                            pron_score = EXCLUDED.pron_score, recognized_text = EXCLUDED.recognized_text,
                            words = EXCLUDED.words, created_at = EXCLUDED.created_at
                        """)
                .param("id", result.recordingId())
                .param("mode", result.mode().name())
                .param("status", result.status().name())
                .param("quota", result.quotaExhausted())
                .param("reference", result.referenceText())
                .param("accuracy", result.accuracy())
                .param("fluency", result.fluency())
                .param("completeness", result.completeness())
                .param("prosody", result.prosody())
                .param("pron", result.pronScore())
                .param("recognized", result.recognizedText())
                .param("words", json.writeValueAsString(result.words()))
                .update();
    }

    @Override
    public Optional<PronunciationResult> findPronunciation(UUID recordingId) {
        return jdbc.sql("SELECT * FROM pronunciation_result WHERE recording_id = :id")
                .param("id", recordingId)
                .query((rs, row) -> new PronunciationResult(
                        (UUID) rs.getObject("recording_id"),
                        PronunciationMode.valueOf(rs.getString("mode")),
                        PronunciationStatus.valueOf(rs.getString("status")),
                        rs.getBoolean("quota_exhausted"),
                        rs.getString("reference_text"),
                        (Double) rs.getObject("accuracy"),
                        (Double) rs.getObject("fluency"),
                        (Double) rs.getObject("completeness"),
                        (Double) rs.getObject("prosody"),
                        (Double) rs.getObject("pron_score"),
                        rs.getString("recognized_text"),
                        json.readValue(rs.getString("words"), ASSESSED)))
                .optional();
    }

    private Recording recording(ResultSet rs, int row) throws SQLException {
        return new Recording(
                (UUID) rs.getObject("id"),
                (UUID) rs.getObject("user_id"),
                (UUID) rs.getObject("idempotency_key"),
                RecordingStatus.valueOf(rs.getString("status")),
                rs.getString("object_key"),
                rs.getString("content_type"),
                rs.getLong("size_bytes"),
                rs.getLong("duration_ms"),
                (UUID) rs.getObject("submission_id"),
                (Integer) rs.getObject("item_ordinal"),
                rs.getBoolean("audio_deleted"),
                rs.getTimestamp("created_at").toInstant(),
                rs.getTimestamp("uploaded_at") == null
                        ? null
                        : rs.getTimestamp("uploaded_at").toInstant(),
                rs.getTimestamp("expires_at").toInstant());
    }

    private static java.sql.@org.jspecify.annotations.Nullable Timestamp timestamp(
            java.time.@org.jspecify.annotations.Nullable Instant at) {
        return at == null ? null : java.sql.Timestamp.from(at);
    }
}
