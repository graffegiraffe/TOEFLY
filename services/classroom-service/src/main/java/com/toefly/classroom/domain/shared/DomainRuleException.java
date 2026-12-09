package com.toefly.classroom.domain.shared;

/** A classroom rule refused a change; {@code code} is the Problem Details slug of docs/05 §3. */
public class DomainRuleException extends RuntimeException {

    private final String code;

    public DomainRuleException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String code() {
        return code;
    }
}
