package com.toefly.mockexam.application.port.in;

/** The plan of the student does not include the right (MOCK_EXAM). */
public class EntitlementRequiredException extends RuntimeException {

    private final String entitlement;

    public EntitlementRequiredException(String entitlement) {
        super("The " + entitlement + " entitlement is required");
        this.entitlement = entitlement;
    }

    public String entitlement() {
        return entitlement;
    }
}
