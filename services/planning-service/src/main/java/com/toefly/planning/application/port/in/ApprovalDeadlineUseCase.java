package com.toefly.planning.application.port.in;

/** The drafts whose 48 hours for the tutor are over go out as they are (AC-04.08.3). */
public interface ApprovalDeadlineUseCase {

    /** Publishes every due draft; returns how many. */
    int autoPublishDue();
}
