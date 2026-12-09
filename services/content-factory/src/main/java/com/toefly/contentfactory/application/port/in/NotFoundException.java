package com.toefly.contentfactory.application.port.in;

/** A job or a report does not exist. */
public class NotFoundException extends RuntimeException {

    public NotFoundException(String message) {
        super(message);
    }
}
