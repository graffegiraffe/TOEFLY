package com.toefly.notification.application.port.out;

/** A dependency of a delivery (SMTP, APNs, profile-service) failed; the dispatcher retries with backoff. */
public class DeliveryUnavailableException extends RuntimeException {

    public DeliveryUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
