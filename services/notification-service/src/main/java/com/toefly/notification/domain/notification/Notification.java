package com.toefly.notification.domain.notification;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * One notification in one channel (docs/03 §6.14). {@code dedupeKey} is unique (INV-NTF-01): the id of the event, the
 * type, the recipient and the channel.
 */
public record Notification(
        UUID id,
        UUID userId,
        NotificationType type,
        NotificationChannel channel,
        NotificationStatus status,
        NotificationPayload payload,
        String dedupeKey,
        boolean immediate,
        @Nullable String reason,
        int attempts,
        Instant scheduledAt,
        @Nullable Instant sentAt,
        @Nullable Instant readAt,
        Instant createdAt) {

    /** Attempts of an external delivery before it is {@code FAILED}; the backoff doubles from one minute. */
    public static final int MAX_ATTEMPTS = 6;

    static final Duration FIRST_BACKOFF = Duration.ofMinutes(1);

    public static String dedupeKey(String source, NotificationType type, UUID userId, NotificationChannel channel) {
        return source + ":" + type.name() + ":" + userId + ":" + channel.name();
    }

    public Notification sent(Instant now, NotificationPayload delivered) {
        return new Notification(
                id,
                userId,
                type,
                channel,
                NotificationStatus.SENT,
                delivered,
                dedupeKey,
                immediate,
                reason,
                attempts + 1,
                scheduledAt,
                now,
                readAt,
                createdAt);
    }

    /** A failed attempt: the next one after 1, 2, 4… minutes, or {@code FAILED} after {@link #MAX_ATTEMPTS}. */
    public Notification failedAttempt(Instant now, String error) {
        int next = attempts + 1;
        if (next >= MAX_ATTEMPTS) {
            return withStatus(NotificationStatus.FAILED, error, next, scheduledAt);
        }
        Instant retryAt = now.plus(FIRST_BACKOFF.multipliedBy(1L << (next - 1)));
        return withStatus(NotificationStatus.PENDING, error, next, retryAt);
    }

    /** No retry can help (the user is gone, the address is missing). */
    public Notification failed(String error) {
        return withStatus(NotificationStatus.FAILED, error, attempts + 1, scheduledAt);
    }

    public Notification suppressed(String why) {
        return withStatus(NotificationStatus.SUPPRESSED, why, attempts, scheduledAt);
    }

    public Notification read(Instant now) {
        if (channel != NotificationChannel.IN_APP || status != NotificationStatus.SENT) {
            return this;
        }
        return new Notification(
                id,
                userId,
                type,
                channel,
                NotificationStatus.READ,
                payload,
                dedupeKey,
                immediate,
                reason,
                attempts,
                scheduledAt,
                sentAt,
                now,
                createdAt);
    }

    private Notification withStatus(NotificationStatus next, @Nullable String why, int tries, Instant at) {
        return new Notification(
                id,
                userId,
                type,
                channel,
                next,
                payload,
                dedupeKey,
                immediate,
                why == null ? null : truncate(why),
                tries,
                at,
                sentAt,
                readAt,
                createdAt);
    }

    private static String truncate(String text) {
        return text.length() <= 40 ? text : text.substring(0, 40);
    }
}
