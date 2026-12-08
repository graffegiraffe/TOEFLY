package com.toefly.classroom.adapter.out.persistence;

import com.toefly.classroom.application.port.out.TutorProfileRepository;
import com.toefly.classroom.domain.tutor.TutorProfile;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcTutorProfileAdapter implements TutorProfileRepository {

    private final JdbcClient jdbc;

    public JdbcTutorProfileAdapter(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<TutorProfile> find(UUID tutorId) {
        return jdbc.sql("SELECT * FROM tutor_profile WHERE tutor_id = :id")
                .param("id", tutorId)
                .query((rs, row) -> new TutorProfile(
                        rs.getObject("tutor_id", UUID.class),
                        rs.getString("display_name"),
                        rs.getString("bio"),
                        rs.getString("timezone"),
                        rs.getInt("version"),
                        Sql.instant(rs, "created_at"),
                        Sql.instant(rs, "updated_at")))
                .optional();
    }

    @Override
    public void insert(TutorProfile profile) {
        jdbc.sql("""
                        INSERT INTO tutor_profile (tutor_id, display_name, bio, timezone, version, created_at, updated_at)
                        VALUES (:id, :name, :bio, :zone, :version, :created, :updated)
                        """)
                .param("id", profile.tutorId())
                .param("name", profile.displayName())
                .param("bio", profile.bio())
                .param("zone", profile.timezone())
                .param("version", profile.version())
                .param("created", Sql.ts(profile.createdAt()))
                .param("updated", Sql.ts(profile.updatedAt()))
                .update();
    }

    @Override
    public boolean update(TutorProfile profile, int expectedVersion) {
        return jdbc.sql("""
                                UPDATE tutor_profile SET display_name = :name, bio = :bio, timezone = :zone,
                                    version = :version, updated_at = :updated
                                WHERE tutor_id = :id AND version = :expected
                                """)
                        .param("id", profile.tutorId())
                        .param("name", profile.displayName())
                        .param("bio", profile.bio())
                        .param("zone", profile.timezone())
                        .param("version", profile.version())
                        .param("updated", Sql.ts(profile.updatedAt()))
                        .param("expected", expectedVersion)
                        .update()
                == 1;
    }
}
