package com.toefly.notification.application.port.in;

/** The resource does not exist or belongs to another user. */
public class NotFoundException extends RuntimeException {

    private final String resourceType;

    public NotFoundException(String resourceType) {
        super("The resource does not exist.");
        this.resourceType = resourceType;
    }

    public String resourceType() {
        return resourceType;
    }
}
