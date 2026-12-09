package com.toefly.notification.domain.notification;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * Kinds of notifications (docs/00-README.md §5.2). {@code configurable} types are in the settings matrix (AC-19.07.1);
 * transactional ones ignore quiet hours and the daily limit and always go by email and in-app (AC-19.07.2,
 * INV-NTF-06).
 */
public enum NotificationType {
    DAILY_REMINDER(Audience.STUDENT, true, false),
    STREAK_SAVER(Audience.STUDENT, true, false),
    REENGAGEMENT(Audience.STUDENT, true, false),
    WEEK_PUBLISHED(Audience.STUDENT, true, false),
    WEEKLY_REVIEW_READY(Audience.ANY, true, false),
    EVALUATION_READY(Audience.STUDENT, true, false),
    MOCK_EXAM_RESULT(Audience.ANY, true, false),
    COMMENT_ADDED(Audience.ANY, true, false),
    WEEK_AWAITING_APPROVAL(Audience.TUTOR, true, false),
    WEEK_AUTO_PUBLISHED(Audience.TUTOR, true, false),
    WEEK_REBALANCED(Audience.ANY, true, false),
    STUDENT_ENROLLED(Audience.TUTOR, true, false),
    STUDENT_LEFT(Audience.ANY, true, false),
    PAYMENT_FAILED(Audience.ANY, false, true),
    TRIAL_ENDING(Audience.STUDENT, true, false),
    PAYMENT_RECEIPT(Audience.ANY, false, true),
    DATA_EXPORT_READY(Audience.ANY, false, true),
    TUTOR_WEEK_UPDATED(Audience.STUDENT, false, false);

    private final Audience audience;
    private final boolean configurable;
    private final boolean transactional;

    NotificationType(Audience audience, boolean configurable, boolean transactional) {
        this.audience = audience;
        this.configurable = configurable;
        this.transactional = transactional;
    }

    public Audience audience() {
        return audience;
    }

    public boolean configurable() {
        return configurable;
    }

    public boolean transactional() {
        return transactional;
    }

    /** Types of the settings matrix for a user with these roles, in canonical order. */
    public static List<NotificationType> configurableFor(boolean student, boolean tutor) {
        return Arrays.stream(values())
                .filter(NotificationType::configurable)
                .filter(type -> type.audience == Audience.ANY
                        || (type.audience == Audience.STUDENT && student)
                        || (type.audience == Audience.TUTOR && tutor))
                .toList();
    }

    public static Optional<NotificationType> parse(String value) {
        return Arrays.stream(values()).filter(type -> type.name().equals(value)).findFirst();
    }
}
