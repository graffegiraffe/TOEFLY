package com.toefly.classroom.application.port.in;

/** A dependency did not answer; the request fails closed with {@code 503 dependency-unavailable}. */
public class DependencyUnavailableException extends RuntimeException {

    private final String dependency;

    public DependencyUnavailableException(String dependency, Throwable cause) {
        super(dependency + " is unavailable", cause);
        this.dependency = dependency;
    }

    public String dependency() {
        return dependency;
    }
}
