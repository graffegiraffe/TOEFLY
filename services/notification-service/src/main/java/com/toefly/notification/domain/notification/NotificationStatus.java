package com.toefly.notification.domain.notification;

/** Internal status of a notification (docs/00-README.md §5.5). */
public enum NotificationStatus {
    PENDING,
    SENT,
    FAILED,
    DEFERRED,
    SUPPRESSED,
    READ;

    public boolean due() {
        return this == PENDING || this == DEFERRED;
    }
}
