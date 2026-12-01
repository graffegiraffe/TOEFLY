package com.toefly.speech.application.port.in;

import com.toefly.common.web.ProblemType;

@ProblemType(value = "consent-required", status = 403, title = "Voice recording consent required")
public class ConsentRequiredException extends RuntimeException {

    public ConsentRequiredException() {
        super("Give consent to voice recordings before you record.");
    }
}
