package com.toefly.mockexam.domain.session;

import com.toefly.common.web.ProblemType;

/** The exam session is completed or abandoned. */
@ProblemType(value = "exam-session-closed", status = 409)
public class ExamSessionClosedException extends RuntimeException {

    public ExamSessionClosedException() {
        super("The exam session is completed or abandoned.");
    }
}
