package com.toefly.notification.adapter.out.persistence;

import com.toefly.notification.application.port.out.TemplateRepository;
import com.toefly.notification.domain.notification.NotificationChannel;
import com.toefly.notification.domain.notification.NotificationType;
import com.toefly.notification.domain.template.Template;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcTemplateAdapter implements TemplateRepository {

    private final JdbcClient jdbc;

    public JdbcTemplateAdapter(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<Template> find(NotificationType type, NotificationChannel channel, String language) {
        return jdbc.sql("SELECT * FROM template WHERE type = :type AND channel = :channel AND language = :language")
                .param("type", type.name())
                .param("channel", channel.name())
                .param("language", language)
                .query(this::map)
                .optional();
    }

    @Override
    public List<Template> all() {
        return jdbc.sql("SELECT * FROM template ORDER BY type, channel, language")
                .query(this::map)
                .list();
    }

    @Override
    public boolean save(Template t, int expectedVersion) {
        if (expectedVersion < 0) {
            return jdbc.sql("""
                            INSERT INTO template (type, language, channel, subject, body, version, updated_at)
                            VALUES (:type, :language, :channel, :subject, :body, :version, now())
                            ON CONFLICT DO NOTHING
                            """)
                            .param("type", t.type().name())
                            .param("language", t.language())
                            .param("channel", t.channel().name())
                            .param("subject", t.subject())
                            .param("body", t.body())
                            .param("version", t.version())
                            .update()
                    == 1;
        }
        return jdbc.sql("""
                        UPDATE template SET subject = :subject, body = :body, version = :version, updated_at = now()
                        WHERE type = :type AND language = :language AND channel = :channel AND version = :expected
                        """)
                        .param("type", t.type().name())
                        .param("language", t.language())
                        .param("channel", t.channel().name())
                        .param("subject", t.subject())
                        .param("body", t.body())
                        .param("version", t.version())
                        .param("expected", expectedVersion)
                        .update()
                == 1;
    }

    private Template map(ResultSet rs, int row) throws SQLException {
        return new Template(
                NotificationType.valueOf(rs.getString("type")),
                rs.getString("language").strip(),
                NotificationChannel.valueOf(rs.getString("channel")),
                rs.getString("subject"),
                rs.getString("body"),
                rs.getInt("version"));
    }
}
