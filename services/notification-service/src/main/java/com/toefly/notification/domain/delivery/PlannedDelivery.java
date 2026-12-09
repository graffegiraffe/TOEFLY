package com.toefly.notification.domain.delivery;

import com.toefly.notification.domain.notification.NotificationChannel;
import com.toefly.notification.domain.notification.NotificationStatus;
import java.time.Instant;
import org.jspecify.annotations.Nullable;

/** One channel of a notification as the policy plans it. */
public record PlannedDelivery(
        NotificationChannel channel,
        NotificationStatus status,
        Instant scheduledAt,
        boolean immediate,
        @Nullable String reason) {

    public static final String PREFERENCE = "PREFERENCE";
    public static final String QUIET_HOURS = "QUIET_HOURS";
    public static final String DAILY_LIMIT = "DAILY_LIMIT";
    public static final String DIGEST = "DIGEST";
}
