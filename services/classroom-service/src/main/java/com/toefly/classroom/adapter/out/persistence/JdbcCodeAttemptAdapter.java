package com.toefly.classroom.adapter.out.persistence;

import com.toefly.classroom.application.port.out.CodeAttemptRepository;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcCodeAttemptAdapter implements CodeAttemptRepository {

    private final JdbcClient jdbc;

    public JdbcCodeAttemptAdapter(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void record(UUID userId, Instant at) {
        jdbc.sql("INSERT INTO code_attempt (user_id, attempted_at) VALUES (:user, :at)")
                .param("user", userId)
                .param("at", Sql.ts(at))
                .update();
    }

    @Override
    public List<Instant> since(UUID userId, Instant since) {
        return jdbc.sql("SELECT attempted_at FROM code_attempt WHERE user_id = :user AND attempted_at >= :since")
                .param("user", userId)
                .param("since", Sql.ts(since))
                .query((rs, row) -> Sql.instant(rs, "attempted_at"))
                .list();
    }

    @Override
    public void clear(UUID userId) {
        jdbc.sql("DELETE FROM code_attempt WHERE user_id = :user")
                .param("user", userId)
                .update();
    }
}
