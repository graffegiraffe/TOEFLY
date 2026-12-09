package com.toefly.mockexam.application.port.in;

/** practice-service did not answer; the client retries with the same Idempotency-Key. */
public class DependencyUnavailableException extends RuntimeException {

    public DependencyUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
