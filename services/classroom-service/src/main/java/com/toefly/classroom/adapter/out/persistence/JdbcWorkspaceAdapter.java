package com.toefly.classroom.adapter.out.persistence;

import com.toefly.classroom.application.port.out.WorkspaceRepository;
import com.toefly.classroom.domain.tutor.Workspace;
import com.toefly.classroom.domain.tutor.WorkspaceState;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcWorkspaceAdapter implements WorkspaceRepository {

    private final JdbcClient jdbc;

    public JdbcWorkspaceAdapter(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<Workspace> find(UUID tutorId) {
        return select(tutorId, "");
    }

    @Override
    public Optional<Workspace> lock(UUID tutorId) {
        return select(tutorId, " FOR UPDATE");
    }

    private Optional<Workspace> select(UUID tutorId, String suffix) {
        return jdbc.sql("SELECT * FROM workspace_state WHERE tutor_id = :id" + suffix)
                .param("id", tutorId)
                .query((rs, row) -> new Workspace(
                        rs.getObject("tutor_id", UUID.class),
                        WorkspaceState.valueOf(rs.getString("status")),
                        rs.getInt("seat_limit"),
                        rs.getString("plan_tier_code"),
                        Sql.instant(rs, "updated_at")))
                .optional();
    }

    @Override
    public void upsert(Workspace workspace) {
        jdbc.sql("""
                        INSERT INTO workspace_state (tutor_id, status, seat_limit, plan_tier_code, updated_at)
                        VALUES (:id, :status, :seats, :tier, :updated)
                        ON CONFLICT (tutor_id) DO UPDATE SET status = EXCLUDED.status,
                            seat_limit = EXCLUDED.seat_limit, plan_tier_code = EXCLUDED.plan_tier_code,
                            updated_at = EXCLUDED.updated_at
                        """)
                .param("id", workspace.tutorId())
                .param("status", workspace.state().name())
                .param("seats", workspace.seatLimit())
                .param("tier", workspace.planTierCode())
                .param("updated", Sql.ts(workspace.updatedAt()))
                .update();
    }
}
