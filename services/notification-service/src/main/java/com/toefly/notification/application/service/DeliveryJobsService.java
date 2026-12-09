package com.toefly.notification.application.service;

import com.toefly.notification.application.port.in.DeliveryJobsUseCase;
import com.toefly.notification.application.port.out.NotificationRepository;
import java.time.Clock;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Transactions of the scheduled jobs: one batch per run, rows locked with {@code SKIP LOCKED}. */
@Service
public class DeliveryJobsService implements DeliveryJobsUseCase {

    private final Dispatcher dispatcher;
    private final ReminderFirer reminders;
    private final NotificationRepository notifications;
    private final NotificationSettings settings;
    private final Clock clock;

    public DeliveryJobsService(
            Dispatcher dispatcher,
            ReminderFirer reminders,
            NotificationRepository notifications,
            NotificationSettings settings,
            Clock clock) {
        this.dispatcher = dispatcher;
        this.reminders = reminders;
        this.notifications = notifications;
        this.settings = settings;
        this.clock = clock;
    }

    @Override
    @Transactional
    public int dispatchDue() {
        return dispatcher.dispatchDue();
    }

    @Override
    @Transactional
    public int fireReminders() {
        return reminders.fire();
    }

    @Override
    @Transactional
    public int purgeExpired() {
        return notifications.deleteCreatedBefore(clock.instant().minus(settings.retention()));
    }
}
