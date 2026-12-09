package com.toefly.mockexam.domain.session;

import com.toefly.common.web.ProblemType;

/** The module is not the current one or is already submitted. */
@ProblemType(value = "exam-module-locked", status = 409)
public class ExamModuleLockedException extends RuntimeException {

    public ExamModuleLockedException() {
        super("The module is not the current one or is already submitted.");
    }
}
