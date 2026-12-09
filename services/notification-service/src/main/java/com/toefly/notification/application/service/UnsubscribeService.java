package com.toefly.notification.application.service;

import com.toefly.notification.application.port.in.UnsubscribeUseCase;
import com.toefly.notification.application.port.out.PreferenceRepository;
import com.toefly.notification.domain.notification.NotificationChannel;
import com.toefly.notification.domain.preference.NotificationPreference;
import com.toefly.notification.domain.unsubscribe.UnsubscribeToken;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** One-click unsubscribe (INV-NTF-05): the signed token is the only credential. */
@Service
public class UnsubscribeService implements UnsubscribeUseCase {

    private final Notifier notifier;
    private final PreferenceRepository preferences;
    private final NotificationSettings settings;
    private final Reminders reminders;

    public UnsubscribeService(
            Notifier notifier, PreferenceRepository preferences, NotificationSettings settings, Reminders reminders) {
        this.notifier = notifier;
        this.preferences = preferences;
        this.settings = settings;
        this.reminders = reminders;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Unsubscription> inspect(String token) {
        return settings.unsubscribe()
                .verify(token)
                .map(subject -> new Unsubscription(
                        subject.type(),
                        preferences
                                .find(subject.userId())
                                .map(preference -> !preference.enabled(subject.type(), NotificationChannel.EMAIL))
                                .orElse(false)));
    }

    @Override
    @Transactional
    public Optional<Unsubscription> unsubscribe(String token) {
        Optional<UnsubscribeToken.Subject> subject = settings.unsubscribe().verify(token);
        subject.ifPresent(who -> {
            NotificationPreference current = notifier.preferenceOf(who.userId());
            NotificationPreference next = current.unsubscribed(who.type());
            if (next != current) {
                preferences.save(next);
                reminders.reschedule(next);
            }
        });
        return subject.map(who -> new Unsubscription(who.type(), true));
    }
}
