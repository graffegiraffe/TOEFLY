package com.toefly.notification.application.service;

import com.toefly.notification.application.port.out.DeviceRepository;
import com.toefly.notification.application.port.out.NotificationRepository;
import com.toefly.notification.application.port.out.PreferenceRepository;
import com.toefly.notification.domain.delivery.DeliveryPolicy;
import com.toefly.notification.domain.delivery.PlannedDelivery;
import com.toefly.notification.domain.delivery.RecipientState;
import com.toefly.notification.domain.notification.Notification;
import com.toefly.notification.domain.notification.NotificationPayload;
import com.toefly.notification.domain.notification.NotificationType;
import com.toefly.notification.domain.preference.NotificationPreference;
import java.time.Clock;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * Creates the rows of one notification by {@link DeliveryPolicy}; the dispatcher delivers them. Runs inside the
 * transaction of the caller (an event or a reminder).
 */
@Component
class Notifier {

    private final NotificationRepository notifications;
    private final PreferenceRepository preferences;
    private final DeviceRepository devices;
    private final Clock clock;

    Notifier(
            NotificationRepository notifications,
            PreferenceRepository preferences,
            DeviceRepository devices,
            Clock clock) {
        this.notifications = notifications;
        this.preferences = preferences;
        this.devices = devices;
        this.clock = clock;
    }

    /**
     * @param source what makes the notification unique besides type, recipient and channel: the event id, or the
     *     reminder and its local date
     * @param at when it is due; {@code null} is now
     * @return how many rows were created (0 for a redelivered source)
     */
    int notify(String source, NotificationType type, UUID userId, NotificationPayload payload, @Nullable Instant at) {
        Instant now = clock.instant();
        Instant due = at == null || at.isBefore(now) ? now : at;
        NotificationPreference preference = preferenceOf(userId);
        Instant dayStart = now.atZone(preference.zone())
                .toLocalDate()
                .atStartOfDay(preference.zone())
                .toInstant();
        RecipientState state = new RecipientState(
                !devices.devices(userId).isEmpty(),
                notifications.immediateExternalSince(userId, dayStart),
                notifications.lastCommentDigestSent(userId).orElse(null),
                notifications.pendingCommentDigest(userId).orElse(null));
        int created = 0;
        for (PlannedDelivery delivery : DeliveryPolicy.plan(type, preference, state, due, now)) {
            Notification row = new Notification(
                    UUID.randomUUID(),
                    userId,
                    type,
                    delivery.channel(),
                    delivery.status(),
                    payload,
                    Notification.dedupeKey(source, type, userId, delivery.channel()),
                    delivery.immediate(),
                    delivery.reason(),
                    0,
                    delivery.scheduledAt(),
                    null,
                    null,
                    now);
            if (notifications.insertIfAbsent(row)) {
                created++;
            }
        }
        return created;
    }

    /** The settings of the user; a user this service has not seen yet gets the defaults. */
    NotificationPreference preferenceOf(UUID userId) {
        return preferences.find(userId).orElseGet(() -> {
            NotificationPreference defaults = NotificationPreference.defaults(userId, Set.of());
            preferences.save(defaults);
            return defaults;
        });
    }
}
