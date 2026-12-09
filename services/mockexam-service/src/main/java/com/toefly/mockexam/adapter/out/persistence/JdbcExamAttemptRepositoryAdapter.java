package com.toefly.mockexam.adapter.out.persistence;

import com.toefly.mockexam.application.port.out.ExamAttemptRepository;
import com.toefly.mockexam.domain.exam.TaskType;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

@Component
public class JdbcExamAttemptRepositoryAdapter implements ExamAttemptRepository {

    private final JdbcClient jdbc;
    private final JsonMapper json;

    public JdbcExamAttemptRepositoryAdapter(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Override
    public void save(StoredAttempt attempt) {
        jdbc.sql("""
                        INSERT INTO exam_attempt (attempt_id, module_id, item_set_id, task_type, attempt, created_at)
                        VALUES (:id, :module, :set, :type, :attempt::jsonb, :at)
                        ON CONFLICT (attempt_id) DO NOTHING
                        """)
                .param("id", attempt.attemptId())
                .param("module", attempt.moduleId())
                .param("set", attempt.itemSetId())
                .param("type", attempt.taskType().name())
                .param("attempt", json.writeValueAsString(attempt.attempt()))
                .param("at", Sql.ts(attempt.createdAt()))
                .update();
    }

    @Override
    public List<StoredAttempt> forModule(UUID moduleId) {
        return jdbc.sql("SELECT * FROM exam_attempt WHERE module_id = :m ORDER BY created_at, attempt_id")
                .param("m", moduleId)
                .query((rs, n) -> new StoredAttempt(
                        Sql.requiredUuid(rs, "attempt_id"),
                        Sql.requiredUuid(rs, "module_id"),
                        Sql.requiredUuid(rs, "item_set_id"),
                        TaskType.valueOf(rs.getString("task_type")),
                        json.readTree(rs.getString("attempt")),
                        Sql.requiredInstant(rs, "created_at")))
                .list();
    }

    @Override
    public void recordAnswer(StoredAnswer answer) {
        jdbc.sql("""
                        INSERT INTO exam_answer (attempt_id, item_id, answer, answered_in_ms, recorded_at)
                        VALUES (:attempt, :item, :answer::jsonb, :ms, :at)
                        ON CONFLICT (attempt_id, item_id) DO UPDATE SET answer = EXCLUDED.answer,
                            answered_in_ms = EXCLUDED.answered_in_ms, recorded_at = EXCLUDED.recorded_at
                        """)
                .param("attempt", answer.attemptId())
                .param("item", answer.itemId())
                .param("answer", json.writeValueAsString(answer.answer()))
                .param("ms", answer.answeredInMs())
                .param("at", Sql.ts(answer.recordedAt()))
                .update();
    }

    @Override
    public List<StoredAnswer> answers(Collection<UUID> attemptIds) {
        if (attemptIds.isEmpty()) {
            return List.of();
        }
        return jdbc.sql("SELECT * FROM exam_answer WHERE attempt_id = ANY (:ids::uuid[])")
                .param("ids", Sql.uuidArray(attemptIds))
                .query((rs, n) -> new StoredAnswer(
                        Sql.requiredUuid(rs, "attempt_id"),
                        Sql.requiredUuid(rs, "item_id"),
                        json.readTree(rs.getString("answer")),
                        rs.getObject("answered_in_ms", Integer.class),
                        Sql.requiredInstant(rs, "recorded_at")))
                .list();
    }
}
