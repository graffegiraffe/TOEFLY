package com.toefly.notification.application.service;

import com.toefly.notification.application.port.in.FeedUseCase;
import com.toefly.notification.application.port.in.NotFoundException;
import com.toefly.notification.application.port.out.NotificationRepository;
import com.toefly.notification.domain.notification.Notification;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The in-app feed: delivered notifications of the last 90 days, newest first (AC-19.08.1). */
@Service
public class FeedService implements FeedUseCase {

    static final int MAX_LIMIT = 100;

    private final NotificationRepository notifications;
    private final Clock clock;

    public FeedService(NotificationRepository notifications, Clock clock) {
        this.notifications = notifications;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public FeedPage page(UUID userId, boolean unreadOnly, @Nullable Instant before, int limit) {
        int size = Math.max(1, Math.min(MAX_LIMIT, limit));
        Instant now = clock.instant();
        List<Notification> rows = notifications.feed(userId, unreadOnly, now, before, size + 1);
        List<Notification> items = rows.size() > size ? rows.subList(0, size) : rows;
        Instant next = rows.size() > size ? items.getLast().scheduledAt() : null;
        return new FeedPage(List.copyOf(items), notifications.unreadCount(userId, now), next);
    }

    @Override
    @Transactional
    public void read(UUID userId, UUID notificationId) {
        Notification notification = notifications
                .findInApp(userId, notificationId)
                .orElseThrow(() -> new NotFoundException("Notification"));
        Notification read = notification.read(clock.instant());
        if (read != notification) {
            notifications.update(read);
        }
    }

    @Override
    @Transactional
    public void readAll(UUID userId) {
        notifications.markAllRead(userId, clock.instant());
    }
}
