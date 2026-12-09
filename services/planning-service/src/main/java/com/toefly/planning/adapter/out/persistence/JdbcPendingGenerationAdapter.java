package com.toefly.planning.adapter.out.persistence;

import com.toefly.planning.application.port.out.PendingGenerationPort;
import com.toefly.planning.domain.week.TaskType;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** {@code pending_generation} (docs/03 §6.8). */
@Repository
public class JdbcPendingGenerationAdapter implements PendingGenerationPort {

    private final JdbcClient jdbc;

    public JdbcPendingGenerationAdapter(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean openExists(UUID weekId, TaskType type) {
        return jdbc.sql("SELECT count(*) FROM pending_generation WHERE week_id = :w AND task_type = :t"
                                + " AND status = 'OPEN'")
                        .param("w", weekId)
                        .param("t", type.name())
                        .query(Integer.class)
                        .single()
                > 0;
    }

    @Override
    public int createdSince(Instant since) {
        return jdbc.sql("SELECT count(*) FROM pending_generation WHERE created_at >= :since")
                .param("since", Timestamp.from(since))
                .query(Integer.class)
                .single();
    }

    @Override
    public void insert(PendingGeneration p) {
        jdbc.sql("""
                        INSERT INTO pending_generation (request_id, week_id, user_id, task_type, needed, filled, status,
                            created_at, updated_at)
                        VALUES (:id, :week, :user, :type, :needed, :filled, :status, :created, :updated)
                        """)
                .param("id", p.requestId())
                .param("week", p.weekId())
                .param("user", p.userId())
                .param("type", p.taskType().name())
                .param("needed", p.needed())
                .param("filled", p.filled())
                .param("status", p.status().name())
                .param("created", Timestamp.from(p.createdAt()))
                .param("updated", Timestamp.from(p.updatedAt()))
                .update();
    }

    @Override
    public Optional<PendingGeneration> findOpen(UUID requestId) {
        return jdbc.sql("SELECT * FROM pending_generation WHERE request_id = :id AND status = 'OPEN' FOR UPDATE")
                .param("id", requestId)
                .query(JdbcPendingGenerationAdapter::row)
                .optional();
    }

    @Override
    public void save(PendingGeneration p) {
        jdbc.sql("UPDATE pending_generation SET filled = :filled, status = :status, updated_at = :updated"
                        + " WHERE request_id = :id")
                .param("id", p.requestId())
                .param("filled", p.filled())
                .param("status", p.status().name())
                .param("updated", Timestamp.from(p.updatedAt()))
                .update();
    }

    @Override
    public void deleteByUser(UUID userId) {
        jdbc.sql("DELETE FROM pending_generation WHERE user_id = :u")
                .param("u", userId)
                .update();
    }

    private static PendingGeneration row(ResultSet rs, int n) throws SQLException {
        return new PendingGeneration(
                rs.getObject("request_id", UUID.class),
                rs.getObject("week_id", UUID.class),
                rs.getObject("user_id", UUID.class),
                TaskType.valueOf(rs.getString("task_type")),
                rs.getInt("needed"),
                rs.getInt("filled"),
                Status.valueOf(rs.getString("status")),
                rs.getTimestamp("created_at").toInstant(),
                rs.getTimestamp("updated_at").toInstant());
    }
}
