package com.toefly.notification.adapter.out.persistence;

import com.toefly.notification.application.port.out.DeviceRepository;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcDeviceAdapter implements DeviceRepository {

    private final JdbcClient jdbc;

    public JdbcDeviceAdapter(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void save(Device device) {
        jdbc.sql("""
                        INSERT INTO device_token (token, user_id, platform, environment, created_at, last_seen_at)
                        VALUES (:token, :user, :platform, :environment, :at, :at)
                        ON CONFLICT (token) DO UPDATE SET user_id = EXCLUDED.user_id, platform = EXCLUDED.platform,
                            environment = EXCLUDED.environment, last_seen_at = EXCLUDED.last_seen_at
                        """)
                .param("token", device.token())
                .param("user", device.userId())
                .param("platform", device.platform())
                .param("environment", device.environment())
                .param("at", Sql.ts(device.registeredAt()))
                .update();
    }

    @Override
    public boolean delete(UUID userId, String token) {
        return jdbc.sql("DELETE FROM device_token WHERE token = :token AND user_id = :user")
                        .param("token", token)
                        .param("user", userId)
                        .update()
                == 1;
    }

    @Override
    public List<Device> devices(UUID userId) {
        return jdbc.sql("SELECT * FROM device_token WHERE user_id = :user ORDER BY last_seen_at DESC")
                .param("user", userId)
                .query((rs, row) -> new Device(
                        rs.getString("token"),
                        rs.getObject("user_id", UUID.class),
                        rs.getString("platform"),
                        rs.getString("environment"),
                        Sql.instant(rs, "last_seen_at")))
                .list();
    }

    @Override
    public void deleteByUser(UUID userId) {
        jdbc.sql("DELETE FROM device_token WHERE user_id = :user")
                .param("user", userId)
                .update();
    }
}
