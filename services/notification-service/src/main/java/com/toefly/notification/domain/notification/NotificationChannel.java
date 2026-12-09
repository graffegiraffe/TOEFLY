package com.toefly.notification.domain.notification;

/** Delivery channel (docs/00-README.md §5.2). */
public enum NotificationChannel {
    EMAIL,
    PUSH,
    IN_APP;

    public boolean external() {
        return this != IN_APP;
    }
}
