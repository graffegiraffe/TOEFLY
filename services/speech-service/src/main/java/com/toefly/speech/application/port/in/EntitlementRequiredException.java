package com.toefly.speech.application.port.in;

import com.toefly.common.web.ProblemType;

@ProblemType(value = "entitlement-required", status = 403, title = "Speaking entitlement required")
public class EntitlementRequiredException extends RuntimeException {

    public EntitlementRequiredException() {
        super("Your plan does not include Speaking.");
    }
}
