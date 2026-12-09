package com.toefly.classroom.domain.tutor;

import com.toefly.classroom.domain.shared.DomainRuleException;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Projection of the tutor's plan: whether the workspace works and how many seats it has (INV-CLS-02). */
public record Workspace(
        UUID tutorId,
        WorkspaceState state,
        int seatLimit,
        @Nullable String planTierCode,
        @Nullable Instant updatedAt) {

    public static final int MAX_SEATS = 30;

    public Workspace {
        if (seatLimit < 0 || seatLimit > MAX_SEATS) {
            throw new DomainRuleException("validation-failed", "seatLimit must be between 0 and " + MAX_SEATS);
        }
    }

    public static Workspace none(UUID tutorId) {
        return new Workspace(tutorId, WorkspaceState.NONE, 0, null, null);
    }

    public boolean active() {
        return state == WorkspaceState.ACTIVE;
    }

    /** Read-only mode after the plan ended still shows the students (AC-26.03.1). */
    public boolean readable() {
        return state != WorkspaceState.NONE;
    }

    public int freeSeats(int seatsUsed) {
        return Math.max(0, seatLimit - seatsUsed);
    }
}
