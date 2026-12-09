package com.toefly.notification.adapter.out.persistence;

import com.toefly.notification.application.port.out.PreferenceRepository;
import com.toefly.notification.domain.notification.NotificationChannel;
import com.toefly.notification.domain.notification.NotificationType;
import com.toefly.notification.domain.preference.ChannelMatrix;
import com.toefly.notification.domain.preference.NotificationPreference;
import com.toefly.notification.domain.preference.QuietHours;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Time;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;

@Repository
public class JdbcPreferenceAdapter implements PreferenceRepository {

    private final JdbcClient jdbc;
    private final JsonMapper json;

    public JdbcPreferenceAdapter(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Override
    public Optional<NotificationPreference> find(UUID userId) {
        return jdbc.sql("SELECT * FROM notification_preference WHERE user_id = :user")
                .param("user", userId)
                .query(this::map)
                .optional();
    }

    @Override
    public void save(NotificationPreference p) {
        jdbc.sql("""
                        INSERT INTO notification_preference (user_id, roles, matrix, quiet_hours_start, quiet_hours_end,
                            timezone, marketing_opt_in, reminder_time, reminder_time_custom, minutes_per_day, onboarded,
                            version, updated_at)
                        VALUES (:user, :roles, CAST(:matrix AS jsonb), :quietStart, :quietEnd, :zone, :marketing,
                            :reminder, :custom, :minutes, :onboarded, :version, now())
                        ON CONFLICT (user_id) DO UPDATE SET roles = EXCLUDED.roles, matrix = EXCLUDED.matrix,
                            quiet_hours_start = EXCLUDED.quiet_hours_start, quiet_hours_end = EXCLUDED.quiet_hours_end,
                            timezone = EXCLUDED.timezone, marketing_opt_in = EXCLUDED.marketing_opt_in,
                            reminder_time = EXCLUDED.reminder_time, reminder_time_custom = EXCLUDED.reminder_time_custom,
                            minutes_per_day = EXCLUDED.minutes_per_day, onboarded = EXCLUDED.onboarded,
                            version = EXCLUDED.version, updated_at = now()
                        """).params(params(p)).update();
    }

    @Override
    public boolean update(NotificationPreference p, int expectedVersion) {
        Map<String, Object> params = params(p);
        params.put("expected", expectedVersion);
        return jdbc.sql("""
                        UPDATE notification_preference
                        SET roles = :roles, matrix = CAST(:matrix AS jsonb), quiet_hours_start = :quietStart,
                            quiet_hours_end = :quietEnd, timezone = :zone, marketing_opt_in = :marketing,
                            reminder_time = :reminder, reminder_time_custom = :custom, minutes_per_day = :minutes,
                            onboarded = :onboarded, version = :version, updated_at = now()
                        WHERE user_id = :user AND version = :expected
                        """).params(params).update() == 1;
    }

    @Override
    public void delete(UUID userId) {
        jdbc.sql("DELETE FROM notification_preference WHERE user_id = :user")
                .param("user", userId)
                .update();
    }

    private Map<String, Object> params(NotificationPreference p) {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("user", p.userId());
        params.put("roles", String.join(",", p.roles().stream().sorted().toList()));
        Map<String, List<String>> disabled = new LinkedHashMap<>();
        p.matrix()
                .disabled()
                .forEach((type, channels) -> disabled.put(
                        type.name(), channels.stream().map(Enum::name).sorted().toList()));
        params.put("matrix", json.writeValueAsString(disabled));
        params.put("quietStart", Time.valueOf(p.quietHours().start()));
        params.put("quietEnd", Time.valueOf(p.quietHours().end()));
        params.put("zone", p.zone().getId());
        params.put("marketing", p.marketingOptIn());
        params.put("reminder", Time.valueOf(p.reminderTime()));
        params.put("custom", p.reminderTimeCustom());
        params.put("minutes", p.minutesPerDay());
        params.put("onboarded", p.onboarded());
        params.put("version", p.version());
        return params;
    }

    private NotificationPreference map(ResultSet rs, int row) throws SQLException {
        Map<NotificationType, Set<NotificationChannel>> disabled = new EnumMap<>(NotificationType.class);
        json.readTree(rs.getString("matrix"))
                .properties()
                .forEach(entry -> NotificationType.parse(entry.getKey()).ifPresent(type -> {
                    Set<NotificationChannel> channels = EnumSet.noneOf(NotificationChannel.class);
                    entry.getValue().forEach(channel -> channels.add(NotificationChannel.valueOf(channel.asString())));
                    disabled.put(type, channels);
                }));
        return new NotificationPreference(
                rs.getObject("user_id", UUID.class),
                Arrays.stream(rs.getString("roles").split(","))
                        .filter(role -> !role.isBlank())
                        .collect(Collectors.toSet()),
                ChannelMatrix.ofDisabled(disabled),
                new QuietHours(
                        rs.getTime("quiet_hours_start").toLocalTime(),
                        rs.getTime("quiet_hours_end").toLocalTime()),
                ZoneId.of(rs.getString("timezone")),
                rs.getBoolean("marketing_opt_in"),
                rs.getTime("reminder_time").toLocalTime(),
                rs.getBoolean("reminder_time_custom"),
                rs.getInt("minutes_per_day"),
                rs.getBoolean("onboarded"),
                rs.getInt("version"));
    }
}
