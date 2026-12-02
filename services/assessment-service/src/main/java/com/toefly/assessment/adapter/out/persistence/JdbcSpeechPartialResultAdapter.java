package com.toefly.assessment.adapter.out.persistence;

import com.toefly.assessment.application.port.out.SpeechPartialResultRepository;
import com.toefly.assessment.domain.speaking.SpeechPartialResult;
import com.toefly.assessment.domain.speaking.SpeechPartialResult.AssessedPhoneme;
import com.toefly.assessment.domain.speaking.SpeechPartialResult.AssessedWord;
import com.toefly.assessment.domain.speaking.SpeechPartialResult.PronunciationPart;
import com.toefly.assessment.domain.speaking.SpeechPartialResult.TranscriptPart;
import com.toefly.assessment.domain.speaking.SpeechPartialResult.WordTiming;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** {@code speech_partial_result}: transcript and pronunciation JSON per recording of a version. */
@Repository
public class JdbcSpeechPartialResultAdapter implements SpeechPartialResultRepository {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final JdbcClient jdbc;

    public JdbcSpeechPartialResultAdapter(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void upsert(SpeechPartialResult result) {
        jdbc.sql("""
                        INSERT INTO speech_partial_result (submission_id, version_no, recording_id, item_ordinal,
                            transcript_json, pronunciation_json, updated_at)
                        VALUES (:s, :v, :r, :ord, CAST(:transcript AS jsonb), CAST(:pronunciation AS jsonb), :at)
                        ON CONFLICT (submission_id, version_no, recording_id) DO UPDATE SET
                            item_ordinal = EXCLUDED.item_ordinal,
                            transcript_json = COALESCE(EXCLUDED.transcript_json, speech_partial_result.transcript_json),
                            pronunciation_json = COALESCE(EXCLUDED.pronunciation_json, speech_partial_result.pronunciation_json),
                            updated_at = EXCLUDED.updated_at
                        """)
                .param("s", result.submissionId())
                .param("v", result.versionNo())
                .param("r", result.recordingId())
                .param("ord", result.itemOrdinal())
                .param("transcript", json(result.transcript()))
                .param("pronunciation", json(result.pronunciation()))
                .param("at", Timestamp.from(result.updatedAt()))
                .update();
    }

    @Override
    public Optional<SpeechPartialResult> find(UUID submissionId, int versionNo, UUID recordingId) {
        return jdbc.sql("""
                        SELECT * FROM speech_partial_result
                        WHERE submission_id = :s AND version_no = :v AND recording_id = :r
                        """)
                .param("s", submissionId)
                .param("v", versionNo)
                .param("r", recordingId)
                .query((rs, n) -> row(rs))
                .optional();
    }

    @Override
    public List<SpeechPartialResult> list(UUID submissionId, int versionNo) {
        return jdbc.sql("""
                        SELECT * FROM speech_partial_result
                        WHERE submission_id = :s AND version_no = :v
                        ORDER BY item_ordinal, recording_id
                        """)
                .param("s", submissionId)
                .param("v", versionNo)
                .query((rs, n) -> row(rs))
                .list();
    }

    @Override
    public void deleteAll(UUID submissionId, int versionNo) {
        jdbc.sql("DELETE FROM speech_partial_result WHERE submission_id = :s AND version_no = :v")
                .param("s", submissionId)
                .param("v", versionNo)
                .update();
    }

    @Override
    public List<SubmissionVersionRef> awaitingSinceBefore(Instant before) {
        return jdbc.sql("""
                        SELECT submission_id, version_no
                        FROM speech_partial_result
                        GROUP BY submission_id, version_no
                        HAVING MIN(updated_at) < :before
                        """)
                .param("before", Timestamp.from(before))
                .query((rs, n) ->
                        new SubmissionVersionRef((UUID) rs.getObject("submission_id"), rs.getInt("version_no")))
                .list();
    }

    private static SpeechPartialResult row(ResultSet rs) throws SQLException {
        return new SpeechPartialResult(
                (UUID) rs.getObject("submission_id"),
                rs.getInt("version_no"),
                (UUID) rs.getObject("recording_id"),
                rs.getInt("item_ordinal"),
                transcript(rs.getString("transcript_json")),
                pronunciation(rs.getString("pronunciation_json")),
                rs.getTimestamp("updated_at").toInstant());
    }

    private static @org.jspecify.annotations.Nullable String json(@org.jspecify.annotations.Nullable Object part) {
        if (part == null) {
            return null;
        }
        try {
            return JSON.writeValueAsString(part);
        } catch (tools.jackson.core.JacksonException failure) {
            throw new IllegalStateException("speech partial json", failure);
        }
    }

    private static @org.jspecify.annotations.Nullable TranscriptPart transcript(
            @org.jspecify.annotations.Nullable String raw) {
        JsonNode node = parse(raw);
        if (node == null) {
            return null;
        }
        List<WordTiming> words = new ArrayList<>();
        for (JsonNode w : node.path("words")) {
            words.add(new WordTiming(
                    w.path("word").asString(""),
                    w.path("startMs").asInt(0),
                    w.path("endMs").asInt(0),
                    w.path("confidence").isNull() || w.path("confidence").isMissingNode()
                            ? null
                            : w.path("confidence").asDouble()));
        }
        return new TranscriptPart(
                node.path("available").asBoolean(true),
                node.path("text").asString(""),
                words,
                node.path("durationMs").asInt(0),
                node.path("fallback").asBoolean(false),
                node.path("retryAfterSeconds").isNull()
                                || node.path("retryAfterSeconds").isMissingNode()
                        ? null
                        : node.path("retryAfterSeconds").asInt());
    }

    private static @org.jspecify.annotations.Nullable PronunciationPart pronunciation(
            @org.jspecify.annotations.Nullable String raw) {
        JsonNode node = parse(raw);
        if (node == null) {
            return null;
        }
        List<AssessedWord> words = new ArrayList<>();
        for (JsonNode w : node.path("words")) {
            List<AssessedPhoneme> phonemes = new ArrayList<>();
            for (JsonNode p : w.path("phonemes")) {
                phonemes.add(new AssessedPhoneme(
                        p.path("ipa").asString(""), p.path("score").asDouble(0)));
            }
            words.add(new AssessedWord(
                    w.path("word").asString(""),
                    w.path("accuracy").asDouble(0),
                    w.path("errorType").asString("None"),
                    w.path("offsetMs").asInt(0),
                    w.path("durationMs").asInt(0),
                    phonemes));
        }
        return new PronunciationPart(
                node.path("quotaExhausted").asBoolean(false),
                node.path("status").asString("UNKNOWN"),
                textOrNull(node.path("referenceText")),
                textOrNull(node.path("recognizedText")),
                doubleOrNull(node.path("accuracy")),
                doubleOrNull(node.path("fluency")),
                doubleOrNull(node.path("completeness")),
                doubleOrNull(node.path("prosody")),
                doubleOrNull(node.path("pronScore")),
                words,
                node.path("retryAfterSeconds").isNull()
                                || node.path("retryAfterSeconds").isMissingNode()
                        ? null
                        : node.path("retryAfterSeconds").asInt());
    }

    private static @org.jspecify.annotations.Nullable JsonNode parse(@org.jspecify.annotations.Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return JSON.readTree(raw);
        } catch (tools.jackson.core.JacksonException failure) {
            throw new IllegalStateException("speech partial json", failure);
        }
    }

    private static @org.jspecify.annotations.Nullable String textOrNull(JsonNode node) {
        return node.isNull() || node.isMissingNode() ? null : node.asString(null);
    }

    private static @org.jspecify.annotations.Nullable Double doubleOrNull(JsonNode node) {
        return node.isNull() || node.isMissingNode() ? null : node.asDouble();
    }
}
