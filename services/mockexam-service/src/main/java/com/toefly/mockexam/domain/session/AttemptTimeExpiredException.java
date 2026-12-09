package com.toefly.mockexam.domain.session;

import com.toefly.common.web.ProblemType;

/** The time of the module is over. */
@ProblemType(value = "attempt-time-expired", status = 409)
public class AttemptTimeExpiredException extends RuntimeException {

    public AttemptTimeExpiredException() {
        super("The time of the module is over.");
    }
}
