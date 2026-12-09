package com.toefly.notification.application.port.out;

import com.toefly.notification.domain.notification.Notification;
import com.toefly.notification.domain.notification.NotificationChannel;
import com.toefly.notification.domain.notification.NotificationType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

public interface NotificationRepository {

    /** Inserts unless the {@code dedupeKey} exists (INV-NTF-01); {@code false} for a duplicate. */
    boolean insertIfAbsent(Notification notification);

    /** Due notifications, locked for this dispatcher ({@code FOR UPDATE SKIP LOCKED}), oldest first. */
    List<Notification> lockDue(Instant now, int limit);

    /** Other due comment notifications of the user and channel, locked: they go out in the same summary. */
    List<Notification> lockDueComments(UUID userId, NotificationChannel channel, Instant now);

    void update(Notification notification);

    /** Immediate external notifications of the user created since {@code from} (the daily limit). */
    int immediateExternalSince(UUID userId, Instant from);

    /** When the last comment summary of the user went out, if any. */
    Optional<Instant> lastCommentDigestSent(UUID userId);

    /** When the comment summary of the user that has not gone out yet is due, if any. */
    Optional<Instant> pendingCommentDigest(UUID userId);

    /** Pending notifications of the type whose payload parameter equals the value: suppressed (INV-NTF-07). */
    int suppressDue(NotificationType type, String param, String value, String reason);

    /** Delivered in-app notifications, newest first; {@code before} is the cursor. */
    List<Notification> feed(UUID userId, boolean unreadOnly, Instant now, @Nullable Instant before, int limit);

    int unreadCount(UUID userId, Instant now);

    Optional<Notification> findInApp(UUID userId, UUID notificationId);

    int markAllRead(UUID userId, Instant now);

    int deleteCreatedBefore(Instant cutoff);

    void deleteByUser(UUID userId);
}
