package com.toefly.practice.adapter.out.persistence;

import com.toefly.practice.application.port.out.TutorLinkPort;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** tutor_student_link; filled by the classroom events. */
@Repository
public class JdbcTutorLinkAdapter implements TutorLinkPort {

    private final JdbcClient jdbc;

    public JdbcTutorLinkAdapter(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean linked(UUID tutorId, UUID studentId) {
        return jdbc.sql(
                        "SELECT EXISTS (SELECT 1 FROM tutor_student_link WHERE tutor_id = :tutor AND student_id = :student)")
                .param("tutor", tutorId)
                .param("student", studentId)
                .query(Boolean.class)
                .single();
    }

    @Override
    public void link(UUID tutorId, UUID studentId) {
        jdbc.sql(
                        "INSERT INTO tutor_student_link (tutor_id, student_id) VALUES (:tutor, :student) ON CONFLICT DO NOTHING")
                .param("tutor", tutorId)
                .param("student", studentId)
                .update();
    }

    @Override
    public void unlink(UUID tutorId, UUID studentId) {
        jdbc.sql("DELETE FROM tutor_student_link WHERE tutor_id = :tutor AND student_id = :student")
                .param("tutor", tutorId)
                .param("student", studentId)
                .update();
    }
}
