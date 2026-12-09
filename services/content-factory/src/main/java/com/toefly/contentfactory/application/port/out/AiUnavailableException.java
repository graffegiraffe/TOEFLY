package com.toefly.contentfactory.application.port.out;

import java.time.Duration;
import org.jspecify.annotations.Nullable;

/**
 * ai-gateway or content-service did not answer. Temporary failures postpone the job without spending an attempt;
 * permanent ones (the answer broke the output schema, {@code 422}) count as a failed attempt.
 */
public class AiUnavailableException extends RuntimeException {

    private final @Nullable Duration retryAfter;
    private final boolean permanent;

    public AiUnavailableException(
            String message, @Nullable Duration retryAfter, boolean permanent, @Nullable Throwable cause) {
        super(message, cause);
        this.retryAfter = retryAfter;
        this.permanent = permanent;
    }

    public @Nullable Duration retryAfter() {
        return retryAfter;
    }

    public boolean permanent() {
        return permanent;
    }
}
