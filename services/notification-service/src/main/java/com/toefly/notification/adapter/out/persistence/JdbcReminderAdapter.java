package com.toefly.notification.adapter.out.persistence;

import com.toefly.notification.application.port.out.ReminderRepository;
import com.toefly.notification.domain.reminder.ReminderKind;
import com.toefly.notification.domain.reminder.ReminderSchedule;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Time;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcReminderAdapter implements ReminderRepository {

    private final JdbcClient jdbc;

    public JdbcReminderAdapter(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<ReminderSchedule> find(UUID userId, ReminderKind kind) {
        return jdbc.sql("SELECT * FROM reminder_schedule WHERE user_id = :user AND kind = :kind")
                .param("user", userId)
                .param("kind", kind.name())
                .query(this::map)
                .optional();
    }

    @Override
    public void save(ReminderSchedule s) {
        jdbc.sql("""
                        INSERT INTO reminder_schedule (id, user_id, kind, local_time, timezone, enabled, next_fire_at)
                        VALUES (:id, :user, :kind, :time, :zone, :enabled, :next)
                        ON CONFLICT (user_id, kind) DO UPDATE SET local_time = EXCLUDED.local_time,
                            timezone = EXCLUDED.timezone, enabled = EXCLUDED.enabled,
                            next_fire_at = EXCLUDED.next_fire_at
                        """)
                .param("id", s.id())
                .param("user", s.userId())
                .param("kind", s.kind().name())
                .param("time", Time.valueOf(s.localTime()))
                .param("zone", s.zone().getId())
                .param("enabled", s.enabled())
                .param("next", Sql.ts(s.nextFireAt()))
                .update();
    }

    @Override
    public List<ReminderSchedule> lockDue(Instant now, int limit) {
        return jdbc.sql("""
                        SELECT * FROM reminder_schedule
                        WHERE enabled AND next_fire_at <= :now
                        ORDER BY next_fire_at
                        LIMIT :limit
                        FOR UPDATE SKIP LOCKED
                        """)
                .param("now", Sql.ts(now))
                .param("limit", limit)
                .query(this::map)
                .list();
    }

    @Override
    public void deleteByUser(UUID userId) {
        jdbc.sql("DELETE FROM reminder_schedule WHERE user_id = :user")
                .param("user", userId)
                .update();
    }

    private ReminderSchedule map(ResultSet rs, int row) throws SQLException {
        return new ReminderSchedule(
                rs.getObject("id", UUID.class),
                rs.getObject("user_id", UUID.class),
                ReminderKind.valueOf(rs.getString("kind")),
                rs.getTime("local_time").toLocalTime(),
                ZoneId.of(rs.getString("timezone")),
                rs.getBoolean("enabled"),
                Sql.optionalInstant(rs, "next_fire_at"));
    }
}
