package com.toefly.notification.adapter.out.persistence;

import com.toefly.notification.application.port.out.TutorLinkRepository;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcTutorLinkAdapter implements TutorLinkRepository {

    private final JdbcClient jdbc;

    public JdbcTutorLinkAdapter(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void link(UUID studentId, UUID tutorId, UUID enrollmentId) {
        jdbc.sql("""
                        INSERT INTO tutor_link (student_id, tutor_id, enrollment_id) VALUES (:student, :tutor, :enrollment)
                        ON CONFLICT (student_id) DO UPDATE SET tutor_id = EXCLUDED.tutor_id,
                            enrollment_id = EXCLUDED.enrollment_id
                        """)
                .param("student", studentId)
                .param("tutor", tutorId)
                .param("enrollment", enrollmentId)
                .update();
    }

    @Override
    public void unlink(UUID studentId, UUID enrollmentId) {
        jdbc.sql("DELETE FROM tutor_link WHERE student_id = :student AND enrollment_id = :enrollment")
                .param("student", studentId)
                .param("enrollment", enrollmentId)
                .update();
    }

    @Override
    public Optional<UUID> tutorOf(UUID studentId) {
        return jdbc.sql("SELECT tutor_id FROM tutor_link WHERE student_id = :student")
                .param("student", studentId)
                .query(UUID.class)
                .optional();
    }

    @Override
    public void deleteByUser(UUID userId) {
        jdbc.sql("DELETE FROM tutor_link WHERE student_id = :user OR tutor_id = :user")
                .param("user", userId)
                .update();
    }
}
