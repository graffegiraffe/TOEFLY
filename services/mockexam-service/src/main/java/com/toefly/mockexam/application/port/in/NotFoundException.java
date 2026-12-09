package com.toefly.mockexam.application.port.in;

/** The session, module or item does not exist or belongs to someone else. */
public class NotFoundException extends RuntimeException {

    public NotFoundException(String message) {
        super(message);
    }
}
