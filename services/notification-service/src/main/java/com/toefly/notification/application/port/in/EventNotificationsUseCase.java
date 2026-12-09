package com.toefly.notification.application.port.in;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Notifications of domain events (AC-19.05.1). Each method runs inside the idempotent consumption of the event
 * ({@code ProcessedEventGuard}); {@code event} also makes the dedupe key of every notification it creates.
 */
public interface EventNotificationsUseCase {

    record WeekTask(UUID weekTaskId, LocalDate localDate, double estimatedMinutes) {}

    /** The consumed event: its id makes the dedupe keys, its time decides whether it still notifies (INV-NTF-08). */
    record EventRef(UUID id, Instant occurredAt) {}

    void weekPublished(
            EventRef event,
            UUID studentId,
            UUID weekId,
            int weekNo,
            LocalDate day1,
            boolean autoPublished,
            List<WeekTask> tasks);

    void weekDraftGenerated(
            EventRef event,
            UUID studentId,
            UUID weekId,
            int weekNo,
            boolean awaitingApproval,
            @Nullable Instant deadline);

    void weekRebalanced(EventRef event, UUID studentId, int weekNo, List<UUID> skipped, Map<UUID, LocalDate> moved);

    void weeklyReviewGenerated(EventRef event, UUID studentId, int weekNo);

    void reengagementMessage(
            EventRef event, UUID studentId, String title, String body, String ctaLabel, String deepLink);

    void submissionEvaluated(
            EventRef event, UUID studentId, UUID submissionId, String taskType, int score, boolean evaluated);

    void examCompleted(
            EventRef event,
            UUID studentId,
            UUID sessionId,
            boolean diagnostic,
            @Nullable Double overall,
            @Nullable String cefr,
            @Nullable Integer comparable);

    void studentEnrolled(EventRef event, UUID enrollmentId, UUID tutorId, UUID studentId);

    void studentUnenrolled(EventRef event, UUID enrollmentId, UUID tutorId, UUID studentId, boolean byStudent);

    void commentAdded(
            EventRef event,
            UUID threadId,
            UUID tutorId,
            UUID authorId,
            boolean authorIsTutor,
            List<UUID> recipients,
            String targetType,
            UUID targetId);

    void paymentFailed(EventRef event, UUID userId, String plan, String reason);

    void paymentSucceeded(
            EventRef event,
            UUID userId,
            String plan,
            @Nullable Integer amountMinor,
            @Nullable String currency,
            Instant periodStart,
            Instant periodEnd,
            boolean testMode,
            @Nullable String receiptUrl);

    void trialEnding(EventRef event, UUID userId, Instant endsAt);
}
