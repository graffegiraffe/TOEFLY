package com.toefly.notification.application.service;

import com.toefly.notification.application.port.in.RecipientUseCase;
import com.toefly.notification.application.port.out.DeviceRepository;
import com.toefly.notification.application.port.out.LearningRepository;
import com.toefly.notification.application.port.out.NotificationRepository;
import com.toefly.notification.application.port.out.PreferenceRepository;
import com.toefly.notification.application.port.out.ReminderRepository;
import com.toefly.notification.application.port.out.TutorLinkRepository;
import com.toefly.notification.domain.preference.NotificationPreference;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Recipients from profile events (docs/03 §6.14). */
@Service
public class RecipientService implements RecipientUseCase {

    private final Notifier notifier;
    private final PreferenceRepository preferences;
    private final Reminders reminders;
    private final NotificationRepository notifications;
    private final ReminderRepository schedules;
    private final DeviceRepository devices;
    private final LearningRepository learning;
    private final TutorLinkRepository tutors;

    public RecipientService(
            Notifier notifier,
            PreferenceRepository preferences,
            Reminders reminders,
            NotificationRepository notifications,
            ReminderRepository schedules,
            DeviceRepository devices,
            LearningRepository learning,
            TutorLinkRepository tutors) {
        this.notifier = notifier;
        this.preferences = preferences;
        this.reminders = reminders;
        this.notifications = notifications;
        this.schedules = schedules;
        this.devices = devices;
        this.learning = learning;
        this.tutors = tutors;
    }

    @Override
    @Transactional
    public void profileCreated(UUID userId, Set<String> roles) {
        NotificationPreference preference = notifier.preferenceOf(userId).withRoles(roles);
        preferences.save(preference);
        reminders.reschedule(preference);
    }

    @Override
    @Transactional
    public void profileChanged(UUID userId, ZoneId zone, int minutesPerDay, LocalTime studyTime, boolean onboarding) {
        NotificationPreference preference =
                notifier.preferenceOf(userId).withProfile(zone, minutesPerDay, studyTime, onboarding);
        preferences.save(preference);
        reminders.reschedule(preference);
    }

    @Override
    @Transactional
    public void marketingConsent(UUID userId, boolean granted) {
        preferences.save(notifier.preferenceOf(userId).withMarketing(granted));
    }

    @Override
    @Transactional
    public void erase(UUID userId) {
        notifications.deleteByUser(userId);
        schedules.deleteByUser(userId);
        devices.deleteByUser(userId);
        learning.deleteByUser(userId);
        tutors.deleteByUser(userId);
        preferences.delete(userId);
    }
}
