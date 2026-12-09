package com.toefly.planning.domain.week;

import java.time.Instant;
import org.jspecify.annotations.Nullable;

/**
 * The approval of a week by the tutor (docs/03-domain-model.md §10.7, AC-04.08.1–04.08.3).
 *
 * @param deadline when the draft goes out without the tutor; null for a week that never waited
 * @param autoPublished published without the tutor: the 48 hours ran out or the learner left the tutor
 * @param tutorEdited the tutor changed the tasks, so a weekly review no longer drafts the week again
 * @param note the note of the tutor on the approval
 */
public record Approval(
        @Nullable Instant deadline,
        boolean autoPublished,
        boolean tutorEdited,
        @Nullable String note) {

    public static final Approval NONE = new Approval(null, false, false, null);
}
