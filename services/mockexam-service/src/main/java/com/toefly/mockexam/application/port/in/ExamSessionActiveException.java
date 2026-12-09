package com.toefly.mockexam.application.port.in;

import java.util.UUID;

/** The student already has an IN_PROGRESS session (INV-EXM-05). */
public class ExamSessionActiveException extends RuntimeException {

    private final UUID sessionId;

    public ExamSessionActiveException(UUID sessionId) {
        super("Finish or exit the exam session that is in progress first");
        this.sessionId = sessionId;
    }

    public UUID sessionId() {
        return sessionId;
    }
}
