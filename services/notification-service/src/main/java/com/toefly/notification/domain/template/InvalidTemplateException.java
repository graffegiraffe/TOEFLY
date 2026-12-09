package com.toefly.notification.domain.template;

/** A template edit with an empty or too long text. */
public class InvalidTemplateException extends RuntimeException {

    public InvalidTemplateException(String message) {
        super(message);
    }
}
