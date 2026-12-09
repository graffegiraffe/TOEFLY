package com.toefly.mockexam.adapter.out.persistence;

import com.toefly.mockexam.application.port.out.ExamEvaluationRepository;
import com.toefly.mockexam.domain.exam.TaskType;
import com.toefly.mockexam.domain.session.Evaluation;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

@Component
public class JdbcExamEvaluationRepositoryAdapter implements ExamEvaluationRepository {

    private final JdbcClient jdbc;

    public JdbcExamEvaluationRepositoryAdapter(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void save(UUID sessionId, UUID userId, Evaluation evaluation, Instant evaluatedAt) {
        jdbc.sql("""
                        INSERT INTO exam_evaluation (submission_id, session_id, user_id, item_set_id, task_type, score,
                            evaluated_at)
                        VALUES (:submission, :session, :user, :set, :type, :score, :at)
                        ON CONFLICT (submission_id) DO UPDATE SET score = EXCLUDED.score,
                            evaluated_at = EXCLUDED.evaluated_at
                        WHERE exam_evaluation.evaluated_at <= EXCLUDED.evaluated_at
                        """)
                .param("submission", evaluation.submissionId())
                .param("session", sessionId)
                .param("user", userId)
                .param("set", evaluation.itemSetId())
                .param("type", evaluation.taskType().name())
                .param("score", Math.round(evaluation.score() * 100) / 100.0)
                .param("at", Sql.ts(evaluatedAt))
                .update();
    }

    @Override
    public List<Evaluation> forSession(UUID sessionId) {
        return jdbc.sql("SELECT * FROM exam_evaluation WHERE session_id = :s ORDER BY evaluated_at")
                .param("s", sessionId)
                .query((rs, n) -> new Evaluation(
                        Sql.requiredUuid(rs, "submission_id"),
                        Sql.requiredUuid(rs, "item_set_id"),
                        TaskType.valueOf(rs.getString("task_type")),
                        rs.getBigDecimal("score").doubleValue()))
                .list();
    }
}
