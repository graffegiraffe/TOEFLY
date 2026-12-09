package com.toefly.classroom.adapter.out.persistence;

import com.toefly.classroom.application.port.out.InvitationRepository;
import com.toefly.classroom.domain.invitation.Invitation;
import com.toefly.classroom.domain.invitation.InvitationCodes.Code;
import com.toefly.classroom.domain.invitation.InvitationCodes.Reference;
import com.toefly.classroom.domain.invitation.InvitationCodes.Token;
import com.toefly.classroom.domain.invitation.InvitationStatus;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcInvitationAdapter implements InvitationRepository {

    private final JdbcClient jdbc;

    public JdbcInvitationAdapter(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean insert(Invitation invitation) {
        try {
            jdbc.sql("""
                            INSERT INTO invitation (id, tutor_id, token, code, max_uses, uses_count, target_email,
                                status, tutor_name, expires_at, revoked_at, created_at)
                            VALUES (:id, :tutor, :token, :code, :max, :uses, :email, :status, :name, :expires,
                                :revoked, :created)
                            """)
                    .param("id", invitation.id())
                    .param("tutor", invitation.tutorId())
                    .param("token", invitation.token())
                    .param("code", invitation.code())
                    .param("max", invitation.maxUses())
                    .param("uses", invitation.usesCount())
                    .param("email", invitation.targetEmail())
                    .param("status", invitation.storedStatus().name())
                    .param("name", invitation.tutorName())
                    .param("expires", Sql.ts(invitation.expiresAt()))
                    .param("revoked", Sql.ts(invitation.revokedAt()))
                    .param("created", Sql.ts(invitation.createdAt()))
                    .update();
            return true;
        } catch (DuplicateKeyException taken) {
            return false;
        }
    }

    @Override
    public void update(Invitation invitation) {
        jdbc.sql("""
                        UPDATE invitation SET uses_count = :uses, status = :status, revoked_at = :revoked
                        WHERE id = :id
                        """)
                .param("id", invitation.id())
                .param("uses", invitation.usesCount())
                .param("status", invitation.storedStatus().name())
                .param("revoked", Sql.ts(invitation.revokedAt()))
                .update();
    }

    @Override
    public Optional<Invitation> findById(UUID id) {
        return jdbc.sql("SELECT * FROM invitation WHERE id = :id")
                .param("id", id)
                .query(JdbcInvitationAdapter::map)
                .optional();
    }

    @Override
    public Optional<Invitation> find(Reference reference, boolean forUpdate) {
        String lock = forUpdate ? " FOR UPDATE" : "";
        return switch (reference) {
            // A code is unique among pending invitations only; a revoked or used one still answers AC-22.03.4.
            case Code code ->
                jdbc.sql("""
                            SELECT * FROM invitation WHERE code = :code
                            ORDER BY (status = 'PENDING') DESC, created_at DESC LIMIT 1""" + lock)
                        .param("code", code.value())
                        .query(JdbcInvitationAdapter::map)
                        .optional();
            case Token token ->
                jdbc.sql("SELECT * FROM invitation WHERE token = :token" + lock)
                        .param("token", token.value())
                        .query(JdbcInvitationAdapter::map)
                        .optional();
        };
    }

    @Override
    public List<Invitation> listByTutor(UUID tutorId, int limit) {
        return jdbc.sql("SELECT * FROM invitation WHERE tutor_id = :tutor ORDER BY created_at DESC LIMIT :limit")
                .param("tutor", tutorId)
                .param("limit", limit)
                .query(JdbcInvitationAdapter::map)
                .list();
    }

    private static Invitation map(ResultSet rs, int row) throws SQLException {
        return new Invitation(
                rs.getObject("id", UUID.class),
                rs.getObject("tutor_id", UUID.class),
                rs.getString("tutor_name"),
                rs.getString("token").strip(),
                rs.getString("code").strip(),
                rs.getInt("max_uses"),
                rs.getInt("uses_count"),
                rs.getString("target_email"),
                InvitationStatus.valueOf(rs.getString("status")),
                Sql.instant(rs, "expires_at"),
                Sql.optionalInstant(rs, "revoked_at"),
                Sql.instant(rs, "created_at"));
    }
}
