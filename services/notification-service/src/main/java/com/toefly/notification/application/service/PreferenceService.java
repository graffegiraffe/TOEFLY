package com.toefly.notification.application.service;

import com.toefly.notification.application.port.in.PreferenceUseCase;
import com.toefly.notification.application.port.in.VersionMismatchException;
import com.toefly.notification.application.port.out.DeviceRepository;
import com.toefly.notification.application.port.out.PreferenceRepository;
import com.toefly.notification.domain.notification.NotificationChannel;
import com.toefly.notification.domain.notification.NotificationType;
import com.toefly.notification.domain.preference.ChannelMatrix;
import com.toefly.notification.domain.preference.NotificationPreference;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Settings → Notifications (AC-19.07.1, AC-19.07.2); a change reschedules the reminders. */
@Service
public class PreferenceService implements PreferenceUseCase {

    private final Notifier notifier;
    private final PreferenceRepository preferences;
    private final DeviceRepository devices;
    private final Reminders reminders;

    public PreferenceService(
            Notifier notifier, PreferenceRepository preferences, DeviceRepository devices, Reminders reminders) {
        this.notifier = notifier;
        this.preferences = preferences;
        this.devices = devices;
        this.reminders = reminders;
    }

    @Override
    @Transactional
    public PreferenceView get(UUID userId, Set<String> roles) {
        return view(notifier.preferenceOf(userId), roles);
    }

    @Override
    @Transactional
    public PreferenceView update(UUID userId, Set<String> roles, int expectedVersion, PreferenceChange change) {
        NotificationPreference current = notifier.preferenceOf(userId);
        if (current.version() != expectedVersion) {
            throw new VersionMismatchException();
        }
        ChannelMatrix matrix = current.matrix();
        for (Map.Entry<NotificationType, Map<NotificationChannel, Boolean>> type :
                change.channels().entrySet()) {
            for (Map.Entry<NotificationChannel, Boolean> channel :
                    type.getValue().entrySet()) {
                matrix = matrix.with(type.getKey(), channel.getKey(), channel.getValue());
            }
        }
        NotificationPreference next = current.edited(matrix, change.quiet(), change.reminderTime());
        if (!preferences.update(next, expectedVersion)) {
            throw new VersionMismatchException();
        }
        reminders.reschedule(next);
        return view(next, roles);
    }

    private PreferenceView view(NotificationPreference preference, Set<String> roles) {
        Set<String> known = roles.isEmpty() ? preference.roles() : roles;
        List<NotificationType> types =
                NotificationType.configurableFor(known.contains("STUDENT"), known.contains("TUTOR"));
        return new PreferenceView(
                preference, types, !devices.devices(preference.userId()).isEmpty());
    }
}
