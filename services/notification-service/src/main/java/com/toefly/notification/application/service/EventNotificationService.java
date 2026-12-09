package com.toefly.notification.application.service;

import com.toefly.notification.application.port.in.EventNotificationsUseCase;
import com.toefly.notification.application.port.in.LearningProgressUseCase;
import com.toefly.notification.application.port.out.LearningRepository;
import com.toefly.notification.application.port.out.NotificationRepository;
import com.toefly.notification.application.port.out.TutorLinkRepository;
import com.toefly.notification.domain.goal.DailyGoal;
import com.toefly.notification.domain.goal.DayPlan;
import com.toefly.notification.domain.goal.PlannedTask;
import com.toefly.notification.domain.notification.NameRef;
import com.toefly.notification.domain.notification.NotificationPayload;
import com.toefly.notification.domain.notification.NotificationType;
import com.toefly.notification.domain.preference.NotificationPreference;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Turns domain events into notifications (AC-19.05.1, docs/12 phase 11b, decision 1) and keeps the projections the
 * reminders need: planned tasks and the goal of the day.
 */
@Service
public class EventNotificationService implements EventNotificationsUseCase, LearningProgressUseCase {

    private static final Logger log = LoggerFactory.getLogger(EventNotificationService.class);

    /** The second {@code WEEK_AWAITING_APPROVAL} goes 12 hours before the auto-publication (AC-19.05.1). */
    static final Duration APPROVAL_REPEAT_BEFORE = Duration.ofHours(12);

    static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("EEE, MMM d", Locale.ENGLISH);
    static final DateTimeFormatter DAY_TIME = DateTimeFormatter.ofPattern("EEE, MMM d, HH:mm", Locale.ENGLISH);

    private final Notifier notifier;
    private final NotificationRepository notifications;
    private final LearningRepository learning;
    private final TutorLinkRepository tutors;
    private final NotificationSettings settings;
    private final Clock clock;

    public EventNotificationService(
            Notifier notifier,
            NotificationRepository notifications,
            LearningRepository learning,
            TutorLinkRepository tutors,
            NotificationSettings settings,
            Clock clock) {
        this.notifier = notifier;
        this.notifications = notifications;
        this.learning = learning;
        this.tutors = tutors;
        this.settings = settings;
        this.clock = clock;
    }

    private void notify(
            EventRef event, NotificationType type, UUID user, NotificationPayload payload, @Nullable Instant at) {
        notify(event, "", type, user, payload, at);
    }

    /** Only fresh events notify (INV-NTF-08); a replay from the start of a topic only rebuilds the projections. */
    private void notify(
            EventRef event,
            String suffix,
            NotificationType type,
            UUID user,
            NotificationPayload payload,
            @Nullable Instant at) {
        if (event.occurredAt().isBefore(clock.instant().minus(settings.maxEventAge()))) {
            log.debug("Event {} of {} is too old to notify {}", event.id(), event.occurredAt(), user);
            return;
        }
        notifier.notify(event.id() + suffix, type, user, payload, at);
    }

    // ---- planning ----

    @Override
    @Transactional
    public void weekPublished(
            EventRef event,
            UUID studentId,
            UUID weekId,
            int weekNo,
            LocalDate day1,
            boolean autoPublished,
            List<WeekTask> tasks) {
        learning.saveTasks(tasks.stream()
                .map(task -> new PlannedTask(
                        task.weekTaskId(),
                        studentId,
                        weekId,
                        weekNo,
                        task.localDate(),
                        task.estimatedMinutes(),
                        false,
                        false))
                .toList());
        notifications.suppressDue(
                NotificationType.WEEK_AWAITING_APPROVAL, "weekId", weekId.toString(), "WEEK_PUBLISHED");
        int minutes = (int) Math.round(
                tasks.stream().mapToDouble(WeekTask::estimatedMinutes).sum());
        notify(
                event,
                NotificationType.WEEK_PUBLISHED,
                studentId,
                NotificationPayload.of(
                        Map.of(
                                "weekNo", Integer.toString(weekNo),
                                "taskCount", Integer.toString(tasks.size()),
                                "tasks", tasks(tasks.size()),
                                "minutes", Integer.toString(minutes),
                                "day1", DAY.format(day1)),
                        "/weeks/" + weekNo,
                        Map.of()),
                null);
        if (autoPublished) {
            tutors.tutorOf(studentId)
                    .ifPresent(tutor -> notify(
                            event,
                            NotificationType.WEEK_AUTO_PUBLISHED,
                            tutor,
                            NotificationPayload.of(
                                    Map.of("weekNo", Integer.toString(weekNo)),
                                    tutorWeek(studentId, weekNo),
                                    Map.of("studentName", student(studentId))),
                            null));
        }
    }

    @Override
    @Transactional
    public void weekDraftGenerated(
            EventRef event,
            UUID studentId,
            UUID weekId,
            int weekNo,
            boolean awaitingApproval,
            @Nullable Instant deadline) {
        Optional<UUID> tutor = tutors.tutorOf(studentId);
        if (!awaitingApproval || tutor.isEmpty()) {
            return;
        }
        ZoneId zone = notifier.preferenceOf(tutor.get()).zone();
        Map<String, String> params = new LinkedHashMap<>();
        params.put("weekNo", Integer.toString(weekNo));
        params.put("weekId", weekId.toString());
        params.put("deadline", deadline == null ? "the deadline" : DAY_TIME.format(deadline.atZone(zone)));
        NotificationPayload payload =
                NotificationPayload.of(params, tutorWeek(studentId, weekNo), Map.of("studentName", student(studentId)));
        notify(event, NotificationType.WEEK_AWAITING_APPROVAL, tutor.get(), payload, null);
        if (deadline != null) {
            Instant repeat = deadline.minus(APPROVAL_REPEAT_BEFORE);
            if (repeat.isAfter(clock.instant().plusSeconds(60))) {
                notify(event, ":repeat", NotificationType.WEEK_AWAITING_APPROVAL, tutor.get(), payload, repeat);
            }
        }
    }

    @Override
    @Transactional
    public void weekRebalanced(
            EventRef event, UUID studentId, int weekNo, List<UUID> skipped, Map<UUID, LocalDate> moved) {
        learning.markSkipped(skipped);
        moved.forEach(learning::move);
        Map<String, String> params =
                Map.of("weekNo", Integer.toString(weekNo), "skipped", Integer.toString(skipped.size()));
        notify(
                event,
                NotificationType.WEEK_REBALANCED,
                studentId,
                NotificationPayload.of(with(params, "whose", "Your"), "/weeks/" + weekNo, Map.of()),
                null);
        tutors.tutorOf(studentId)
                .ifPresent(tutor -> notify(
                        event,
                        NotificationType.WEEK_REBALANCED,
                        tutor,
                        NotificationPayload.of(
                                params, tutorWeek(studentId, weekNo), Map.of("whose", possessive(studentId))),
                        null));
    }

    // ---- tutor-agent ----

    @Override
    @Transactional
    public void weeklyReviewGenerated(EventRef event, UUID studentId, int weekNo) {
        Map<String, String> params = Map.of("weekNo", Integer.toString(weekNo));
        notify(
                event,
                NotificationType.WEEKLY_REVIEW_READY,
                studentId,
                NotificationPayload.of(with(params, "whose", "Your"), "/weeks/" + weekNo + "/review", Map.of()),
                null);
        tutors.tutorOf(studentId)
                .ifPresent(tutor -> notify(
                        event,
                        NotificationType.WEEKLY_REVIEW_READY,
                        tutor,
                        NotificationPayload.of(
                                params, "/tutor/students/" + studentId, Map.of("whose", possessive(studentId))),
                        null));
    }

    @Override
    @Transactional
    public void reengagementMessage(
            EventRef event, UUID studentId, String title, String body, String ctaLabel, String deepLink) {
        notify(
                event,
                NotificationType.REENGAGEMENT,
                studentId,
                NotificationPayload.of(
                        Map.of("title", title, "body", body, "cta", ctaLabel), webPath(deepLink), Map.of()),
                null);
    }

    // ---- assessment and mockexam ----

    @Override
    @Transactional
    public void submissionEvaluated(
            EventRef event, UUID studentId, UUID submissionId, String taskType, int score, boolean evaluated) {
        if (!evaluated) {
            return;
        }
        notify(
                event,
                NotificationType.EVALUATION_READY,
                studentId,
                NotificationPayload.of(
                        Map.of("taskName", taskName(taskType), "score", score + "/5"),
                        "/review/submissions/" + submissionId,
                        Map.of()),
                null);
    }

    @Override
    @Transactional
    public void examCompleted(
            EventRef event,
            UUID studentId,
            UUID sessionId,
            boolean diagnostic,
            @Nullable Double overall,
            @Nullable String cefr,
            @Nullable Integer comparable) {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("examName", diagnostic ? "diagnostic" : "mock exam");
        params.put("overall", overall == null ? "not set" : band(overall));
        params.put("cefr", cefr == null ? "not set" : cefr);
        params.put("comparable", comparable == null ? "not set" : comparable.toString());
        String link = (diagnostic ? "/diagnostic/" : "/exams/") + sessionId + "/result";
        notify(
                event,
                NotificationType.MOCK_EXAM_RESULT,
                studentId,
                NotificationPayload.of(with(params, "whose", "Your"), link, Map.of()),
                null);
        tutors.tutorOf(studentId)
                .ifPresent(tutor -> notify(
                        event,
                        NotificationType.MOCK_EXAM_RESULT,
                        tutor,
                        NotificationPayload.of(
                                params, "/tutor/students/" + studentId, Map.of("whose", possessive(studentId))),
                        null));
    }

    // ---- classroom ----

    @Override
    @Transactional
    public void studentEnrolled(EventRef event, UUID enrollmentId, UUID tutorId, UUID studentId) {
        tutors.link(studentId, tutorId, enrollmentId);
        notify(
                event,
                NotificationType.STUDENT_ENROLLED,
                tutorId,
                NotificationPayload.of(
                        Map.of(), "/tutor/students/" + studentId, Map.of("studentName", student(studentId))),
                null);
    }

    @Override
    @Transactional
    public void studentUnenrolled(EventRef event, UUID enrollmentId, UUID tutorId, UUID studentId, boolean byStudent) {
        tutors.unlink(studentId, enrollmentId);
        if (byStudent) {
            notify(
                    event,
                    NotificationType.STUDENT_LEFT,
                    tutorId,
                    NotificationPayload.of(
                            Map.of("detail", "The seat is free again."),
                            "/tutor/students",
                            Map.of("otherName", new NameRef(studentId, "a student", false))),
                    null);
        } else {
            notify(
                    event,
                    NotificationType.STUDENT_LEFT,
                    studentId,
                    NotificationPayload.of(
                            Map.of("detail", "Your progress is saved."),
                            "/today",
                            Map.of("otherName", new NameRef(tutorId, "your tutor", false))),
                    null);
        }
    }

    @Override
    @Transactional
    public void commentAdded(
            EventRef event,
            UUID threadId,
            UUID tutorId,
            UUID authorId,
            boolean authorIsTutor,
            List<UUID> recipients,
            String targetType,
            UUID targetId) {
        UUID studentId = authorIsTutor
                ? recipients.stream()
                        .filter(id -> !id.equals(tutorId))
                        .findFirst()
                        .orElse(authorId)
                : authorId;
        for (UUID recipient : recipients) {
            if (recipient.equals(authorId)) {
                continue;
            }
            boolean toTutor = recipient.equals(tutorId);
            notify(
                    event,
                    NotificationType.COMMENT_ADDED,
                    recipient,
                    NotificationPayload.of(
                            Map.of("targetName", targetName(targetType), "threadId", threadId.toString()),
                            commentLink(targetType, targetId, studentId, toTutor),
                            Map.of(
                                    "authorName",
                                    new NameRef(authorId, authorIsTutor ? "Your tutor" : "Your student", false))),
                    null);
        }
    }

    // ---- billing ----

    @Override
    @Transactional
    public void paymentFailed(EventRef event, UUID userId, String plan, String reason) {
        notify(
                event,
                NotificationType.PAYMENT_FAILED,
                userId,
                NotificationPayload.of(Map.of("plan", planName(plan), "reason", reason), "/billing", Map.of()),
                null);
    }

    @Override
    @Transactional
    public void paymentSucceeded(
            EventRef event,
            UUID userId,
            String plan,
            @Nullable Integer amountMinor,
            @Nullable String currency,
            Instant periodStart,
            Instant periodEnd,
            boolean testMode,
            @Nullable String receiptUrl) {
        ZoneId zone = notifier.preferenceOf(userId).zone();
        Map<String, String> params = new LinkedHashMap<>();
        params.put("plan", planName(plan));
        params.put("amount", amount(amountMinor, currency));
        params.put("period", DAY.format(periodStart.atZone(zone)) + " to " + DAY.format(periodEnd.atZone(zone)));
        params.put("testMark", testMode ? "Test payment. " : "");
        notify(
                event,
                NotificationType.PAYMENT_RECEIPT,
                userId,
                NotificationPayload.of(params, receiptUrl == null ? "/billing" : receiptUrl, Map.of()),
                null);
    }

    @Override
    @Transactional
    public void trialEnding(EventRef event, UUID userId, Instant endsAt) {
        ZoneId zone = notifier.preferenceOf(userId).zone();
        notify(
                event,
                NotificationType.TRIAL_ENDING,
                userId,
                NotificationPayload.of(Map.of("endsOn", "on " + DAY.format(endsAt.atZone(zone))), "/billing", Map.of()),
                null);
    }

    // ---- the goal of the day ----

    @Override
    @Transactional
    public void timeTracked(UUID userId, LocalDate localDate, int activeSeconds) {
        NotificationPreference preference = notifier.preferenceOf(userId);
        DailyGoal goal = learning.goal(userId).orElseGet(() -> DailyGoal.start(userId, localDate));
        learning.saveGoal(goal.tracked(localDate, activeSeconds, preference.minutesPerDay()));
    }

    @Override
    @Transactional
    public void taskCompleted(UUID userId, UUID weekTaskId, LocalDate localDate) {
        learning.markDone(weekTaskId);
        DailyGoal goal = learning.goal(userId).orElseGet(() -> DailyGoal.start(userId, localDate));
        DayPlan day = new DayPlan(learning.tasksOn(userId, localDate));
        learning.saveGoal(day.allDone() ? goal.allTasksDone(localDate) : goal.on(localDate));
    }

    // ---- texts ----

    /** "1 task", "12 tasks". */
    static String tasks(int count) {
        return count == 1 ? "1 task" : count + " tasks";
    }

    static String tutorWeek(UUID studentId, int weekNo) {
        return "/tutor/students/" + studentId + "/weeks/" + weekNo;
    }

    private static NameRef student(UUID studentId) {
        return new NameRef(studentId, "Your student", false);
    }

    private static NameRef possessive(UUID studentId) {
        return new NameRef(studentId, "Your student", true);
    }

    private static Map<String, String> with(Map<String, String> params, String name, String value) {
        Map<String, String> next = new LinkedHashMap<>(params);
        next.put(name, value);
        return next;
    }

    /** A deep link of tutor-agent ({@code toefly://today}, {@code /today}) as a path of the web app. */
    static String webPath(String deepLink) {
        String link = deepLink.strip();
        int scheme = link.indexOf("://");
        if (scheme >= 0) {
            link = "/" + link.substring(scheme + 3);
        }
        return link.startsWith("/") ? link : "/" + link;
    }

    static String taskName(String taskType) {
        return switch (taskType) {
            case "WRITE_EMAIL" -> "email";
            case "WRITE_ACADEMIC_DISCUSSION" -> "academic discussion post";
            case "LISTEN_AND_REPEAT" -> "Listen and Repeat answer";
            case "TAKE_AN_INTERVIEW" -> "interview";
            default -> "answer";
        };
    }

    static String targetName(String targetType) {
        return switch (targetType) {
            case "SUBMISSION_VERSION" -> "the essay";
            case "WEEK" -> "the week";
            case "WEEKLY_REVIEW" -> "the weekly review";
            default -> "a task";
        };
    }

    static String commentLink(String targetType, UUID targetId, UUID studentId, boolean toTutor) {
        if ("SUBMISSION_VERSION".equals(targetType)) {
            return toTutor
                    ? "/tutor/students/" + studentId + "/submissions/" + targetId
                    : "/review/submissions/" + targetId;
        }
        return toTutor ? "/tutor/students/" + studentId : "/today";
    }

    static String planName(String plan) {
        return switch (plan) {
            case "STUDENT_PRO" -> "Pro";
            case "TUTOR" -> "Tutor";
            case "TUTOR_PLUS" -> "Tutor Plus";
            default -> "your plan";
        };
    }

    static String band(double band) {
        return BigDecimal.valueOf(band).setScale(1, RoundingMode.HALF_UP).toPlainString();
    }

    static String amount(@Nullable Integer minor, @Nullable String currency) {
        if (minor == null || currency == null) {
            return "the payment";
        }
        return BigDecimal.valueOf(minor, 2).toPlainString() + " " + currency.toUpperCase(Locale.ROOT);
    }
}
