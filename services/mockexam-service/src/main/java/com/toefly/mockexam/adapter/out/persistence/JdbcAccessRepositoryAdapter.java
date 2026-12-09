package com.toefly.mockexam.adapter.out.persistence;

import com.toefly.mockexam.application.port.out.AccessRepository;
import java.time.Instant;
import java.util.Collection;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

@Component
public class JdbcAccessRepositoryAdapter implements AccessRepository {

    private final JdbcClient jdbc;

    public JdbcAccessRepositoryAdapter(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean entitled(UUID userId, String entitlement) {
        return jdbc.sql("SELECT :e = ANY (features) FROM entitlement_view WHERE user_id = :u")
                .param("e", entitlement)
                .param("u", userId)
                .query(Boolean.class)
                .optional()
                .orElse(false);
    }

    @Override
    public void entitlements(UUID userId, Collection<String> entitlements, long version, Instant at) {
        jdbc.sql("""
                        INSERT INTO entitlement_view (user_id, features, version, updated_at)
                        VALUES (:u, :f, :v, :at)
                        ON CONFLICT (user_id) DO UPDATE
                        SET features = EXCLUDED.features, version = EXCLUDED.version, updated_at = EXCLUDED.updated_at
                        WHERE entitlement_view.version <= EXCLUDED.version
                        """)
                .param("u", userId)
                .param("f", entitlements.toArray(String[]::new))
                .param("v", version)
                .param("at", Sql.ts(at))
                .update();
    }
}
