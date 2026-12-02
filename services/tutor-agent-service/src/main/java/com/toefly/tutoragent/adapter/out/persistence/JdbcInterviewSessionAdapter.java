package com.toefly.tutoragent.adapter.out.persistence;

import com.toefly.tutoragent.application.port.out.InterviewSessionRepository;
import com.toefly.tutoragent.domain.interview.InterviewScript;
import com.toefly.tutoragent.domain.interview.InterviewSession;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** Take an Interview sessions; the script is one JSON document, the submission is linked later. */
@Component
public class JdbcInterviewSessionAdapter implements InterviewSessionRepository {

    private final JdbcClient jdbc;
    private final JsonMapper json;

    public JdbcInterviewSessionAdapter(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Override
    public void save(InterviewSession session) {
        jdbc.sql("""
                        INSERT INTO interview_session (id, user_id, item_set_id, week_task_id, questions, submission_id,
                            started_at)
                        VALUES (:id, :u, :set, :task, :q::jsonb, :sub, :at)
                        ON CONFLICT (id) DO UPDATE SET submission_id = EXCLUDED.submission_id
                        """)
                .param("id", session.id())
                .param("u", session.userId())
                .param("set", session.itemSetId())
                .param("task", session.weekTaskId())
                .param("q", json.writeValueAsString(session.script()))
                .param("sub", session.submissionId())
                .param("at", Timestamp.from(session.createdAt()))
                .update();
    }

    @Override
    public Optional<InterviewSession> find(UUID sessionId) {
        return jdbc.sql("SELECT * FROM interview_session WHERE id = :id")
                .param("id", sessionId)
                .query((rs, n) -> session(rs))
                .optional();
    }

    private InterviewSession session(ResultSet rs) throws SQLException {
        return new InterviewSession(
                rs.getObject("id", UUID.class),
                rs.getObject("user_id", UUID.class),
                rs.getObject("item_set_id", UUID.class),
                rs.getObject("week_task_id", UUID.class),
                json.readValue(rs.getString("questions"), InterviewScript.class),
                rs.getObject("submission_id", UUID.class),
                rs.getTimestamp("started_at").toInstant());
    }
}
