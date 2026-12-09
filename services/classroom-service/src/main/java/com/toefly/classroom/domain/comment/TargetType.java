package com.toefly.classroom.domain.comment;

/** Objects a thread can be attached to (docs/03 §6.12, docs/05 §6.11). */
public enum TargetType {
    SUBMISSION_VERSION,
    WEEK,
    WEEK_TASK,
    ATTEMPT,
    WEEKLY_REVIEW
}
