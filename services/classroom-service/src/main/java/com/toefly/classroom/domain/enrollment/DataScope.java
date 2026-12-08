package com.toefly.classroom.domain.enrollment;

import java.util.EnumSet;
import java.util.Set;

/** Categories of the learner's data a tutor reads (AC-22.03.1); the tutor chat and payments are never shared. */
public enum DataScope {
    WEEKS,
    TASKS,
    SUBMISSIONS,
    RECORDINGS,
    SCORES,
    TIME,
    REVIEWS;

    /** The consent screen of v1 offers all categories together. */
    public static Set<DataScope> all() {
        return EnumSet.allOf(DataScope.class);
    }
}
