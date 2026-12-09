package com.toefly.notification.adapter.out.persistence;

import com.toefly.notification.application.port.out.NotificationRepository;
import com.toefly.notification.domain.notification.Notification;
import com.toefly.notification.domain.notification.NotificationChannel;
import com.toefly.notification.domain.notification.NotificationStatus;
import com.toefly.notification.domain.notification.NotificationType;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;

@Repository
public class JdbcNotificationAdapter implements NotificationRepository {

    private final JdbcClient jdbc;
    private final JsonMapper json;

    public JdbcNotificationAdapter(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Override
    public boolean insertIfAbsent(Notification n) {
        return jdbc.sql("""
                        INSERT INTO notification (id, user_id, type, channel, status, payload, dedupe_key, immediate,
                            reason, attempts, scheduled_at, sent_at, read_at, created_at)
                        VALUES (:id, :user, :type, :channel, :status, CAST(:payload AS jsonb), :key, :immediate,
                            :reason, :attempts, :scheduled, :sent, :read, :created)
                        ON CONFLICT (dedupe_key) DO NOTHING
                        """)
                        .param("id", n.id())
                        .param("user", n.userId())
                        .param("type", n.type().name())
                        .param("channel", n.channel().name())
                        .param("status", n.status().name())
                        .param("payload", PayloadJson.write(json, n.payload()))
                        .param("key", n.dedupeKey())
                        .param("immediate", n.immediate())
                        .param("reason", n.reason())
                        .param("attempts", n.attempts())
                        .param("scheduled", Sql.ts(n.scheduledAt()))
                        .param("sent", Sql.ts(n.sentAt()))
                        .param("read", Sql.ts(n.readAt()))
                        .param("created", Sql.ts(n.createdAt()))
                        .update()
                == 1;
    }

    @Override
    public List<Notification> lockDue(Instant now, int limit) {
        return jdbc.sql("""
                        SELECT * FROM notification
                        WHERE status IN ('PENDING', 'DEFERRED') AND scheduled_at <= :now
                        ORDER BY scheduled_at
                        LIMIT :limit
                        FOR UPDATE SKIP LOCKED
                        """)
                .param("now", Sql.ts(now))
                .param("limit", limit)
                .query(this::map)
                .list();
    }

    @Override
    public List<Notification> lockDueComments(UUID userId, NotificationChannel channel, Instant now) {
        return jdbc.sql("""
                        SELECT * FROM notification
                        WHERE user_id = :user AND type = 'COMMENT_ADDED' AND channel = :channel
                          AND status IN ('PENDING', 'DEFERRED') AND scheduled_at <= :now
                        ORDER BY scheduled_at
                        FOR UPDATE SKIP LOCKED
                        """)
                .param("user", userId)
                .param("channel", channel.name())
                .param("now", Sql.ts(now))
                .query(this::map)
                .list();
    }

    @Override
    public void update(Notification n) {
        jdbc.sql("""
                        UPDATE notification
                        SET status = :status, payload = CAST(:payload AS jsonb), reason = :reason,
                            attempts = :attempts, scheduled_at = :scheduled, sent_at = :sent, read_at = :read
                        WHERE id = :id
                        """)
                .param("id", n.id())
                .param("status", n.status().name())
                .param("payload", PayloadJson.write(json, n.payload()))
                .param("reason", n.reason())
                .param("attempts", n.attempts())
                .param("scheduled", Sql.ts(n.scheduledAt()))
                .param("sent", Sql.ts(n.sentAt()))
                .param("read", Sql.ts(n.readAt()))
                .update();
    }

    @Override
    public int immediateExternalSince(UUID userId, Instant from) {
        return jdbc.sql("""
                        SELECT count(*) FROM notification
                        WHERE user_id = :user AND channel <> 'IN_APP' AND immediate AND created_at >= :from
                        """)
                .param("user", userId)
                .param("from", Sql.ts(from))
                .query(Integer.class)
                .single();
    }

    @Override
    public Optional<Instant> lastCommentDigestSent(UUID userId) {
        return jdbc.sql("""
                        SELECT max(sent_at) FROM notification
                        WHERE user_id = :user AND type = 'COMMENT_ADDED' AND channel <> 'IN_APP' AND status = 'SENT'
                        """)
                .param("user", userId)
                .query((rs, row) -> Optional.ofNullable(Sql.firstInstant(rs)))
                .single();
    }

    @Override
    public Optional<Instant> pendingCommentDigest(UUID userId) {
        return jdbc.sql("""
                        SELECT min(scheduled_at) FROM notification
                        WHERE user_id = :user AND type = 'COMMENT_ADDED' AND channel <> 'IN_APP'
                          AND status IN ('PENDING', 'DEFERRED')
                        """)
                .param("user", userId)
                .query((rs, row) -> Optional.ofNullable(Sql.firstInstant(rs)))
                .single();
    }

    @Override
    public int suppressDue(NotificationType type, String param, String value, String reason) {
        return jdbc.sql("""
                        UPDATE notification SET status = 'SUPPRESSED', reason = :reason
                        WHERE type = :type AND status IN ('PENDING', 'DEFERRED')
                          AND payload -> 'params' ->> :param = :value
                        """)
                .param("type", type.name())
                .param("param", param)
                .param("value", value)
                .param("reason", reason)
                .update();
    }

    @Override
    public List<Notification> feed(UUID userId, boolean unreadOnly, Instant now, @Nullable Instant before, int limit) {
        return jdbc.sql("""
                        SELECT * FROM notification
                        WHERE user_id = :user AND channel = 'IN_APP' AND status IN ('SENT', 'READ')
                          AND scheduled_at <= :now
                          AND (CAST(:before AS timestamptz) IS NULL OR scheduled_at < :before)
                          AND (NOT :unread OR status = 'SENT')
                        ORDER BY scheduled_at DESC, id
                        LIMIT :limit
                        """)
                .param("user", userId)
                .param("now", Sql.ts(now))
                .param("before", Sql.ts(before))
                .param("unread", unreadOnly)
                .param("limit", limit)
                .query(this::map)
                .list();
    }

    @Override
    public int unreadCount(UUID userId, Instant now) {
        return jdbc.sql("""
                        SELECT count(*) FROM notification
                        WHERE user_id = :user AND channel = 'IN_APP' AND status = 'SENT' AND scheduled_at <= :now
                        """)
                .param("user", userId)
                .param("now", Sql.ts(now))
                .query(Integer.class)
                .single();
    }

    @Override
    public Optional<Notification> findInApp(UUID userId, UUID notificationId) {
        return jdbc.sql("""
                        SELECT * FROM notification
                        WHERE id = :id AND user_id = :user AND channel = 'IN_APP' AND status IN ('SENT', 'READ')
                        """)
                .param("id", notificationId)
                .param("user", userId)
                .query(this::map)
                .optional();
    }

    @Override
    public int markAllRead(UUID userId, Instant now) {
        return jdbc.sql("""
                        UPDATE notification SET status = 'READ', read_at = :now
                        WHERE user_id = :user AND channel = 'IN_APP' AND status = 'SENT' AND scheduled_at <= :now
                        """).param("user", userId).param("now", Sql.ts(now)).update();
    }

    @Override
    public int deleteCreatedBefore(Instant cutoff) {
        return jdbc.sql("DELETE FROM notification WHERE created_at < :cutoff")
                .param("cutoff", Sql.ts(cutoff))
                .update();
    }

    @Override
    public void deleteByUser(UUID userId) {
        jdbc.sql("DELETE FROM notification WHERE user_id = :user")
                .param("user", userId)
                .update();
    }

    private Notification map(ResultSet rs, int row) throws SQLException {
        return new Notification(
                rs.getObject("id", UUID.class),
                rs.getObject("user_id", UUID.class),
                NotificationType.valueOf(rs.getString("type")),
                NotificationChannel.valueOf(rs.getString("channel")),
                NotificationStatus.valueOf(rs.getString("status")),
                PayloadJson.read(json, rs.getString("payload")),
                rs.getString("dedupe_key"),
                rs.getBoolean("immediate"),
                rs.getString("reason"),
                rs.getInt("attempts"),
                Sql.instant(rs, "scheduled_at"),
                Sql.optionalInstant(rs, "sent_at"),
                Sql.optionalInstant(rs, "read_at"),
                Sql.instant(rs, "created_at"));
    }
}
