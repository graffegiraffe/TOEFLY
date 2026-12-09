package com.toefly.notification.application.port.in;

/** Work of the scheduled jobs (ShedLock): delivery, reminders and retention. */
public interface DeliveryJobsUseCase {

    /** Sends due notifications; returns how many were handled. */
    int dispatchDue();

    /** Fires due reminders; returns how many schedules fired. */
    int fireReminders();

    /** Deletes notifications older than 90 days (docs/10 §9). */
    int purgeExpired();
}
