package com.toefly.mockexam.application.port.in;

/** The session has modules left, so it has no result yet. */
public class ExamResultNotReadyException extends RuntimeException {

    public ExamResultNotReadyException() {
        super("The exam session has no result yet");
    }
}
