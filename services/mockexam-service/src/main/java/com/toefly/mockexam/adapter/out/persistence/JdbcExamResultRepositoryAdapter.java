package com.toefly.mockexam.adapter.out.persistence;

import com.toefly.mockexam.application.port.out.ExamResultRepository;
import com.toefly.mockexam.domain.exam.ExamKind;
import com.toefly.mockexam.domain.exam.TaskType;
import com.toefly.mockexam.domain.session.ExamResult;
import com.toefly.mockexam.domain.session.SectionResult;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

@Component
public class JdbcExamResultRepositoryAdapter implements ExamResultRepository {

    private static final TypeReference<List<SectionResult>> SECTIONS = new TypeReference<>() {};

    private final JdbcClient jdbc;
    private final JsonMapper json;

    public JdbcExamResultRepositoryAdapter(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Override
    public void save(ExamResult result, Instant at) {
        jdbc.sql("""
                        INSERT INTO exam_result (session_id, user_id, kind, sections, overall, cefr, comparable_0_120,
                            weak_task_types, provisional, created_at, updated_at)
                        VALUES (:session, :user, :kind, :sections::jsonb, :overall, :cefr, :comparable,
                            :weak::text[], :provisional, :at, :at)
                        ON CONFLICT (session_id) DO UPDATE SET sections = EXCLUDED.sections,
                            overall = EXCLUDED.overall, cefr = EXCLUDED.cefr,
                            comparable_0_120 = EXCLUDED.comparable_0_120, weak_task_types = EXCLUDED.weak_task_types,
                            provisional = EXCLUDED.provisional, updated_at = EXCLUDED.updated_at
                        """)
                .param("session", result.sessionId())
                .param("user", result.userId())
                .param("kind", result.kind().name())
                .param("sections", json.writeValueAsString(result.sections()))
                .param("overall", result.overall())
                .param("cefr", result.cefr())
                .param("comparable", result.comparable0to120())
                .param(
                        "weak",
                        "{"
                                + String.join(
                                        ",",
                                        result.weakTaskTypes().stream()
                                                .map(Enum::name)
                                                .toList()) + "}")
                .param("provisional", result.provisional())
                .param("at", Sql.ts(at))
                .update();
    }

    @Override
    public Optional<StoredResult> find(UUID sessionId) {
        return jdbc.sql("SELECT * FROM exam_result WHERE session_id = :s")
                .param("s", sessionId)
                .query((rs, n) -> stored(rs))
                .optional();
    }

    @Override
    public List<StoredResult> list(UUID userId, @Nullable ExamKind kind, @Nullable Cursor after, int limit) {
        return jdbc.sql("""
                        SELECT * FROM exam_result
                        WHERE user_id = :user
                          AND (CAST(:kind AS text) IS NULL OR kind = :kind)
                          AND (CAST(:at AS timestamptz) IS NULL OR (created_at, session_id) < (:at, :id))
                        ORDER BY created_at DESC, session_id DESC
                        LIMIT :limit
                        """)
                .param("user", userId)
                .param("kind", kind == null ? null : kind.name())
                .param("at", after == null ? null : Sql.ts(after.at()))
                .param("id", after == null ? null : after.sessionId())
                .param("limit", limit)
                .query((rs, n) -> stored(rs))
                .list();
    }

    private StoredResult stored(ResultSet rs) throws SQLException {
        BigDecimal overall = rs.getBigDecimal("overall");
        return new StoredResult(
                new ExamResult(
                        Sql.requiredUuid(rs, "session_id"),
                        Sql.requiredUuid(rs, "user_id"),
                        ExamKind.valueOf(rs.getString("kind")),
                        json.readValue(rs.getString("sections"), SECTIONS),
                        overall == null ? null : overall.doubleValue(),
                        Sql.strings(rs.getArray("weak_task_types")).stream()
                                .map(TaskType::valueOf)
                                .toList()),
                Sql.requiredInstant(rs, "created_at"));
    }
}
