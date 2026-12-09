package com.toefly.notification.adapter.in.web;

import com.toefly.common.web.CursorCodec;
import com.toefly.notification.adapter.in.web.api.NotificationsApi;
import com.toefly.notification.adapter.in.web.dto.Notification;
import com.toefly.notification.adapter.in.web.dto.NotificationPage;
import com.toefly.notification.adapter.in.web.dto.NotificationType;
import com.toefly.notification.adapter.in.web.dto.PageInfo;
import com.toefly.notification.application.port.in.FeedUseCase;
import com.toefly.notification.domain.notification.NotificationStatus;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.RestController;

/** The in-app feed (US-19.08, docs/05 §6.13). */
@RestController
public class NotificationController implements NotificationsApi {

    static final String CURSOR = "notifications";

    private final FeedUseCase feed;
    private final CurrentUser currentUser;

    public NotificationController(FeedUseCase feed, CurrentUser currentUser) {
        this.feed = feed;
        this.currentUser = currentUser;
    }

    @Override
    @PreAuthorize("hasAnyRole('STUDENT', 'TUTOR')")
    public ResponseEntity<NotificationPage> listNotifications(
            @Nullable Boolean unreadOnly, @Nullable String cursor, @Nullable Integer limit) {
        String fingerprint = CURSOR + ":" + Boolean.TRUE.equals(unreadOnly);
        Instant before = cursor == null
                ? null
                : Instant.parse(CursorCodec.decode(cursor, fingerprint).getFirst());
        var page = feed.page(
                currentUser.get().userId(), Boolean.TRUE.equals(unreadOnly), before, CursorCodec.limit(limit));
        Instant next = page.nextBefore();
        return ResponseEntity.ok(new NotificationPage()
                .items(page.items().stream().map(NotificationController::item).toList())
                .unreadCount(page.unreadCount())
                .page(new PageInfo()
                        .hasMore(next != null)
                        .nextCursor(next == null ? null : CursorCodec.encode(fingerprint, List.of(next.toString())))));
    }

    @Override
    @PreAuthorize("hasAnyRole('STUDENT', 'TUTOR')")
    public ResponseEntity<Void> markNotificationRead(UUID notificationId) {
        feed.read(currentUser.get().userId(), notificationId);
        return ResponseEntity.noContent().build();
    }

    @Override
    @PreAuthorize("hasAnyRole('STUDENT', 'TUTOR')")
    public ResponseEntity<Void> markAllNotificationsRead() {
        feed.readAll(currentUser.get().userId());
        return ResponseEntity.noContent().build();
    }

    static Notification item(com.toefly.notification.domain.notification.Notification row) {
        var payload = row.payload();
        return new Notification()
                .notificationId(row.id())
                .type(NotificationType.fromValue(row.type().name()))
                .title(payload.title() == null ? "" : payload.title())
                .body(payload.body() == null ? "" : payload.body())
                .link(payload.link())
                .createdAt(row.scheduledAt().atOffset(ZoneOffset.UTC))
                .read(row.status() == NotificationStatus.READ)
                .readAt(row.readAt() == null ? null : row.readAt().atOffset(ZoneOffset.UTC));
    }
}
