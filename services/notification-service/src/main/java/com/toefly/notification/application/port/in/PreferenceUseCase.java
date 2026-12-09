package com.toefly.notification.application.port.in;

import com.toefly.notification.domain.notification.NotificationChannel;
import com.toefly.notification.domain.notification.NotificationType;
import com.toefly.notification.domain.preference.NotificationPreference;
import com.toefly.notification.domain.preference.QuietHours;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Settings → Notifications (AC-19.07.1, AC-19.07.2). */
public interface PreferenceUseCase {

    record PreferenceView(NotificationPreference preference, List<NotificationType> types, boolean hasPushDevice) {}

    record PreferenceChange(
            Map<NotificationType, Map<NotificationChannel, Boolean>> channels,
            LocalTime reminderTime,
            QuietHours quiet) {}

    /** The settings; {@code roles} of the token decide which types are listed. */
    PreferenceView get(UUID userId, Set<String> roles);

    /** @throws VersionMismatchException when {@code expectedVersion} is not the stored one */
    PreferenceView update(UUID userId, Set<String> roles, int expectedVersion, PreferenceChange change);
}
