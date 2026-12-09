package com.toefly.classroom.adapter.out.persistence;

import com.toefly.classroom.application.port.out.EnrollmentRepository;
import com.toefly.classroom.domain.enrollment.Consent;
import com.toefly.classroom.domain.enrollment.DataScope;
import com.toefly.classroom.domain.enrollment.EndedBy;
import com.toefly.classroom.domain.enrollment.Enrollment;
import com.toefly.classroom.domain.enrollment.EnrollmentStatus;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Repository
public class JdbcEnrollmentAdapter implements EnrollmentRepository {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final JdbcClient jdbc;

    public JdbcEnrollmentAdapter(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void insert(Enrollment enrollment) {
        jdbc.sql("""
                        INSERT INTO enrollment (id, tutor_id, student_id, invitation_id, status, consent, tutor_name,
                            student_name, student_email, ended_by, started_at, ended_at)
                        VALUES (:id, :tutor, :student, :invitation, :status, :consent::jsonb, :tutorName,
                            :studentName, :email, :endedBy, :started, :ended)
                        """)
                .param("id", enrollment.id())
                .param("tutor", enrollment.tutorId())
                .param("student", enrollment.studentId())
                .param("invitation", enrollment.invitationId())
                .param("status", enrollment.status().name())
                .param("consent", consent(enrollment.consent()))
                .param("tutorName", enrollment.tutorName())
                .param("studentName", enrollment.studentName())
                .param("email", enrollment.studentEmail())
                .param(
                        "endedBy",
                        enrollment.endedBy() == null
                                ? null
                                : enrollment.endedBy().name())
                .param("started", Sql.ts(enrollment.startedAt()))
                .param("ended", Sql.ts(enrollment.endedAt()))
                .update();
    }

    @Override
    public void update(Enrollment enrollment) {
        jdbc.sql("UPDATE enrollment SET status = :status, ended_by = :endedBy, ended_at = :ended WHERE id = :id")
                .param("id", enrollment.id())
                .param("status", enrollment.status().name())
                .param(
                        "endedBy",
                        enrollment.endedBy() == null
                                ? null
                                : enrollment.endedBy().name())
                .param("ended", Sql.ts(enrollment.endedAt()))
                .update();
    }

    @Override
    public Optional<Enrollment> findById(UUID id) {
        return jdbc.sql("SELECT * FROM enrollment WHERE id = :id")
                .param("id", id)
                .query(JdbcEnrollmentAdapter::map)
                .optional();
    }

    @Override
    public Optional<Enrollment> findActiveByStudent(UUID studentId) {
        return jdbc.sql("SELECT * FROM enrollment WHERE student_id = :student AND status = 'ACTIVE'")
                .param("student", studentId)
                .query(JdbcEnrollmentAdapter::map)
                .optional();
    }

    @Override
    public List<Enrollment> listActiveByTutor(UUID tutorId) {
        return jdbc.sql("SELECT * FROM enrollment WHERE tutor_id = :tutor AND status = 'ACTIVE' ORDER BY started_at")
                .param("tutor", tutorId)
                .query(JdbcEnrollmentAdapter::map)
                .list();
    }

    @Override
    public int countActiveByTutor(UUID tutorId) {
        return jdbc.sql("SELECT count(*) FROM enrollment WHERE tutor_id = :tutor AND status = 'ACTIVE'")
                .param("tutor", tutorId)
                .query(Integer.class)
                .single();
    }

    @Override
    public List<Enrollment> listByUser(UUID userId) {
        return jdbc.sql(
                        "SELECT * FROM enrollment WHERE student_id = :user OR tutor_id = :user ORDER BY started_at DESC")
                .param("user", userId)
                .query(JdbcEnrollmentAdapter::map)
                .list();
    }

    private static String consent(Consent consent) {
        Map<String, Object> json = new LinkedHashMap<>();
        json.put("scopes", consent.scopes().stream().map(Enum::name).toList());
        json.put("acceptedAt", consent.acceptedAt().toString());
        json.put("policyVersion", consent.policyVersion());
        return JSON.writeValueAsString(json);
    }

    private static Enrollment map(ResultSet rs, int row) throws SQLException {
        JsonNode consent = JSON.readTree(rs.getString("consent"));
        String endedBy = rs.getString("ended_by");
        return new Enrollment(
                rs.getObject("id", UUID.class),
                rs.getObject("tutor_id", UUID.class),
                rs.getObject("student_id", UUID.class),
                rs.getObject("invitation_id", UUID.class),
                EnrollmentStatus.valueOf(rs.getString("status")),
                new Consent(
                        consent.path("scopes")
                                .valueStream()
                                .map(scope -> DataScope.valueOf(scope.asString()))
                                .collect(Collectors.toSet()),
                        Instant.parse(consent.path("acceptedAt").asString()),
                        consent.path("policyVersion").asString()),
                rs.getString("tutor_name"),
                rs.getString("student_name"),
                rs.getString("student_email"),
                Sql.instant(rs, "started_at"),
                Sql.optionalInstant(rs, "ended_at"),
                endedBy == null ? null : EndedBy.valueOf(endedBy));
    }
}
