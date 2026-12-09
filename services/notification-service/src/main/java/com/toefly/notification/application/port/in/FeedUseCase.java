package com.toefly.notification.application.port.in;

import com.toefly.notification.domain.notification.Notification;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** The in-app feed (US-19.08). */
public interface FeedUseCase {

    record FeedPage(
            List<Notification> items,
            int unreadCount,
            @Nullable Instant nextBefore) {}

    FeedPage page(UUID userId, boolean unreadOnly, @Nullable Instant before, int limit);

    void read(UUID userId, UUID notificationId);

    void readAll(UUID userId);
}
