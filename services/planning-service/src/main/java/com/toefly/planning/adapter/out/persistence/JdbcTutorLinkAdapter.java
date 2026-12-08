package com.toefly.planning.adapter.out.persistence;

import com.toefly.planning.application.port.out.TutorLinkPort;
import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;

/** {@code tutor_student_link}: one row per active enrollment. */
@Repository
public class JdbcTutorLinkAdapter implements TutorLinkPort {

    private final JdbcClient jdbc;
    private final JsonMapper json;

    public JdbcTutorLinkAdapter(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Override
    public void link(TutorLink link) {
        jdbc.sql("""
                        INSERT INTO tutor_student_link (tutor_id, student_id, enrollment_id, scopes, linked_at)
                        VALUES (:tutor, :student, :enrollment, CAST(:scopes AS jsonb), :linkedAt)
                        ON CONFLICT (tutor_id, student_id) DO UPDATE SET enrollment_id = EXCLUDED.enrollment_id,
                            scopes = EXCLUDED.scopes, linked_at = EXCLUDED.linked_at
                        """)
                .param("tutor", link.tutorId())
                .param("student", link.studentId())
                .param("enrollment", link.enrollmentId())
                .param("scopes", json.writeValueAsString(link.scopes()))
                .param("linkedAt", Timestamp.from(link.linkedAt()))
                .update();
    }

    @Override
    public boolean unlink(UUID tutorId, UUID studentId) {
        return jdbc.sql("DELETE FROM tutor_student_link WHERE tutor_id = :tutor AND student_id = :student")
                        .param("tutor", tutorId)
                        .param("student", studentId)
                        .update()
                > 0;
    }

    @Override
    public boolean linked(UUID tutorId, UUID studentId) {
        return jdbc.sql("""
                        SELECT EXISTS (SELECT 1 FROM tutor_student_link
                            WHERE tutor_id = :tutor AND student_id = :student)
                        """)
                .param("tutor", tutorId)
                .param("student", studentId)
                .query(Boolean.class)
                .single();
    }

    @Override
    public Optional<UUID> tutorOf(UUID studentId) {
        return jdbc.sql("""
                        SELECT tutor_id FROM tutor_student_link WHERE student_id = :student
                        ORDER BY linked_at DESC LIMIT 1
                        """)
                .param("student", studentId)
                .query(UUID.class)
                .optional();
    }

    @Override
    public List<UUID> studentsOf(UUID tutorId) {
        return jdbc.sql("SELECT student_id FROM tutor_student_link WHERE tutor_id = :tutor ORDER BY linked_at")
                .param("tutor", tutorId)
                .query(UUID.class)
                .list();
    }

    @Override
    public void deleteByStudent(UUID studentId) {
        jdbc.sql("DELETE FROM tutor_student_link WHERE student_id = :student")
                .param("student", studentId)
                .update();
    }
}
