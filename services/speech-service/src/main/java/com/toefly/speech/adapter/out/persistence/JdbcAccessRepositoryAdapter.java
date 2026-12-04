package com.toefly.speech.adapter.out.persistence;

import com.toefly.speech.application.port.out.AccessRepository;
import java.time.Instant;
import java.util.Collection;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Consent and entitlement projections. No entitlement row means the rights of STUDENT_FREE, which include SPEAKING
 * (docs/12, phase 6, decision 10).
 */
@Component
public class JdbcAccessRepositoryAdapter implements AccessRepository {

    static final Set<String> FREE = Set.of("AI_WRITING_CHECK", "AI_SPEAKING_CHECK", "SPEAKING", "WEEKLY_REVIEW");

    private final JdbcClient jdbc;

    public JdbcAccessRepositoryAdapter(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean voiceConsent(UUID userId) {
        return jdbc.sql("SELECT granted FROM consent_view WHERE user_id = :u")
                .param("u", userId)
                .query(Boolean.class)
                .optional()
                .orElse(false);
    }

    @Override
    public boolean entitled(UUID userId, String entitlement) {
        return jdbc.sql("SELECT :e = ANY (features) FROM entitlement_view WHERE user_id = :u")
                .param("e", entitlement)
                .param("u", userId)
                .query(Boolean.class)
                .optional()
                .orElseGet(() -> FREE.contains(entitlement));
    }

    @Override
    public void consent(UUID userId, boolean granted, Instant changedAt) {
        jdbc.sql("""
                        INSERT INTO consent_view (user_id, granted, changed_at)
                        VALUES (:u, :g, :at)
                        ON CONFLICT (user_id) DO UPDATE SET granted = EXCLUDED.granted, changed_at = EXCLUDED.changed_at
                        """)
                .param("u", userId)
                .param("g", granted)
                .param("at", timestamp(changedAt))
                .update();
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
                .param("at", timestamp(at))
                .update();
    }

    @Override
    public void deleteUser(UUID userId) {
        jdbc.sql("DELETE FROM consent_view WHERE user_id = :u")
                .param("u", userId)
                .update();
        jdbc.sql("DELETE FROM entitlement_view WHERE user_id = :u")
                .param("u", userId)
                .update();
    }

    private static java.sql.@org.jspecify.annotations.Nullable Timestamp timestamp(
            java.time.@org.jspecify.annotations.Nullable Instant at) {
        return at == null ? null : java.sql.Timestamp.from(at);
    }
}
