package com.toefly.mockexam.domain.session;

import com.toefly.common.web.ProblemType;

/** Speaking can be skipped only in the diagnostic. */
@ProblemType(value = "conflict", status = 409)
public class SpeakingSkipNotAllowedException extends RuntimeException {

    public SpeakingSkipNotAllowedException() {
        super("Speaking can be skipped only in the diagnostic.");
    }
}
