package com.toefly.speech.application.port.in;

import com.toefly.common.web.ProblemType;

@ProblemType(value = "not-found", status = 404)
public class NotFoundException extends RuntimeException {

    public NotFoundException(String message) {
        super(message);
    }
}
