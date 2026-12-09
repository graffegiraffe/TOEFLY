package com.toefly.notification.domain.preference;

import com.toefly.notification.domain.notification.NotificationChannel;
import com.toefly.notification.domain.notification.NotificationType;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Set;
import java.util.UUID;

/**
 * Notification settings of a user (docs/03 §6.14): the channel matrix, quiet hours, the reminder time and the copy of
 * the profile values the reminders need (time zone, daily minutes). {@code version} is the ETag of the settings.
 */
public record NotificationPreference(
        UUID userId,
        Set<String> roles,
        ChannelMatrix matrix,
        QuietHours quietHours,
        ZoneId zone,
        boolean marketingOptIn,
        LocalTime reminderTime,
        boolean reminderTimeCustom,
        int minutesPerDay,
        boolean onboarded,
        int version) {

    public static final LocalTime DEFAULT_REMINDER = LocalTime.of(19, 0);
    public static final int DEFAULT_MINUTES = 30;
    /** The zone of a user whose profile has none yet (a tutor without onboarding), shown as "UTC". */
    public static final ZoneId UTC = ZoneId.of("UTC");

    public NotificationPreference {
        roles = Set.copyOf(roles);
        if (minutesPerDay < 1) {
            minutesPerDay = DEFAULT_MINUTES;
        }
    }

    public static NotificationPreference defaults(UUID userId, Set<String> roles) {
        return new NotificationPreference(
                userId,
                roles.isEmpty() ? Set.of("STUDENT") : roles,
                ChannelMatrix.allOn(),
                QuietHours.DEFAULT,
                UTC,
                false,
                DEFAULT_REMINDER,
                false,
                DEFAULT_MINUTES,
                false,
                0);
    }

    public boolean student() {
        return roles.contains("STUDENT");
    }

    public boolean tutor() {
        return roles.contains("TUTOR");
    }

    public boolean enabled(NotificationType type, NotificationChannel channel) {
        return matrix.enabled(type, channel);
    }

    /**
     * Values of {@code onboarding-completed} or {@code preferences-updated}: the reminder follows the study time of the
     * profile until the user picks a reminder time here.
     */
    public NotificationPreference withProfile(ZoneId zone, int minutesPerDay, LocalTime studyTime, boolean onboarding) {
        return new NotificationPreference(
                userId,
                roles,
                matrix,
                quietHours,
                zone,
                marketingOptIn,
                reminderTimeCustom ? reminderTime : studyTime,
                reminderTimeCustom,
                minutesPerDay,
                onboarded || onboarding,
                version);
    }

    public NotificationPreference withRoles(Set<String> next) {
        return new NotificationPreference(
                userId,
                next.isEmpty() ? roles : next,
                matrix,
                quietHours,
                zone,
                marketingOptIn,
                reminderTime,
                reminderTimeCustom,
                minutesPerDay,
                onboarded,
                version);
    }

    public NotificationPreference withMarketing(boolean optIn) {
        return new NotificationPreference(
                userId,
                roles,
                matrix,
                quietHours,
                zone,
                optIn,
                reminderTime,
                reminderTimeCustom,
                minutesPerDay,
                onboarded,
                version);
    }

    /** A change from the settings screen: the version grows. */
    public NotificationPreference edited(ChannelMatrix nextMatrix, QuietHours quiet, LocalTime reminder) {
        boolean custom = reminderTimeCustom || !reminder.equals(reminderTime);
        return new NotificationPreference(
                userId,
                roles,
                nextMatrix,
                quiet,
                zone,
                marketingOptIn,
                reminder,
                custom,
                minutesPerDay,
                onboarded,
                version + 1);
    }

    /** One-click unsubscribe from the emails of one type (INV-NTF-05). */
    public NotificationPreference unsubscribed(NotificationType type) {
        if (!type.configurable() || !matrix.enabled(type, NotificationChannel.EMAIL)) {
            return this;
        }
        return new NotificationPreference(
                userId,
                roles,
                matrix.with(type, NotificationChannel.EMAIL, false),
                quietHours,
                zone,
                marketingOptIn,
                reminderTime,
                reminderTimeCustom,
                minutesPerDay,
                onboarded,
                version + 1);
    }
}
