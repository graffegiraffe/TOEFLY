package com.toefly.notification.application.port.in;

/** {@code If-Match} names an older version (412). */
public class VersionMismatchException extends RuntimeException {

    public VersionMismatchException() {
        super("The resource was changed by another request.");
    }
}
