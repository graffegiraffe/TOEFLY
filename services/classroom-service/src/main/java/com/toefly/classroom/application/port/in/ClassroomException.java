package com.toefly.classroom.application.port.in;

import java.util.Map;
import org.jspecify.annotations.Nullable;

/** A refused request with its Problem Details slug (docs/05 §3) and optional extension members. */
public class ClassroomException extends RuntimeException {

    private final Kind kind;
    private final String code;
    private final Map<String, Object> properties;
    private final @Nullable Long retryAfterSeconds;

    public ClassroomException(
            Kind kind, String code, String message, Map<String, Object> properties, @Nullable Long retryAfterSeconds) {
        super(message);
        this.kind = kind;
        this.code = code;
        this.properties = Map.copyOf(properties);
        this.retryAfterSeconds = retryAfterSeconds;
    }

    public ClassroomException(Kind kind, String code, String message) {
        this(kind, code, message, Map.of(), null);
    }

    public static ClassroomException notFound(String message) {
        return new ClassroomException(Kind.NOT_FOUND, "not-found", message);
    }

    public static ClassroomException forbidden(String code, String message) {
        return new ClassroomException(Kind.FORBIDDEN, code, message);
    }

    public static ClassroomException conflict(String code, String message) {
        return new ClassroomException(Kind.CONFLICT, code, message);
    }

    public static ClassroomException invalid(String message) {
        return new ClassroomException(Kind.BAD_REQUEST, "validation-failed", message);
    }

    public static ClassroomException notYourStudent() {
        return forbidden("not-your-student", "This learner is not your student.");
    }

    public static ClassroomException entitlementRequired() {
        return new ClassroomException(
                Kind.FORBIDDEN,
                "entitlement-required",
                "Choose a tutor plan to open your workspace.",
                Map.of("requiredEntitlement", "TUTOR_WORKSPACE", "upgradeUrl", "/billing/plans"),
                null);
    }

    public Kind kind() {
        return kind;
    }

    public String code() {
        return code;
    }

    public Map<String, Object> properties() {
        return properties;
    }

    public @Nullable Long retryAfterSeconds() {
        return retryAfterSeconds;
    }

    public enum Kind {
        BAD_REQUEST,
        FORBIDDEN,
        NOT_FOUND,
        CONFLICT,
        PRECONDITION_FAILED,
        PRECONDITION_REQUIRED,
        UNPROCESSABLE,
        TOO_MANY_REQUESTS,
        UNAVAILABLE
    }
}
