package com.toefly.notification.config;

import com.toefly.notification.application.port.in.DeliveryJobsUseCase;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Scheduled work under ShedLock (docs/04 §3.15): delivery every 10 seconds, reminders every minute (US-19.03),
 * retention of 90 days once a night (docs/10 §9, {@code NotificationRetentionJob}).
 */
@Component
class NotificationJobs {

    static final int MAX_BATCHES_PER_TICK = 20;

    private final DeliveryJobsUseCase jobs;
    private final NotificationProperties properties;

    NotificationJobs(DeliveryJobsUseCase jobs, NotificationProperties properties) {
        this.jobs = jobs;
        this.properties = properties;
    }

    @Scheduled(fixedDelayString = "${toefly.notification.jobs.dispatch-interval:PT10S}")
    @SchedulerLock(name = "notification-dispatch", lockAtMostFor = "PT5M")
    void dispatch() {
        if (!properties.jobs().enabled()) {
            return;
        }
        for (int batch = 0; batch < MAX_BATCHES_PER_TICK && jobs.dispatchDue() >= properties.batch(); batch++) {
            // a full batch: there may be more due notifications
        }
    }

    @Scheduled(cron = "${toefly.notification.jobs.reminder-cron:5 * * * * *}")
    @SchedulerLock(name = "notification-reminders", lockAtMostFor = "PT5M")
    void reminders() {
        if (properties.jobs().enabled()) {
            jobs.fireReminders();
        }
    }

    @Scheduled(cron = "${toefly.notification.jobs.retention-cron:0 30 3 * * *}")
    @SchedulerLock(name = "notification-retention", lockAtMostFor = "PT30M")
    void retention() {
        if (properties.jobs().enabled()) {
            jobs.purgeExpired();
        }
    }
}
