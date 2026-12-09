package com.toefly.contentfactory.domain.rules;

/**
 * One broken rule.
 *
 * @param code stable rule code such as {@code ctw.gap-count}
 * @param detail English text for the report and the feedback to the generator
 */
public record Violation(String code, Severity severity, String detail) {

    public static Violation fail(String code, String detail) {
        return new Violation(code, Severity.FAIL, detail);
    }

    public static Violation warn(String code, String detail) {
        return new Violation(code, Severity.WARN, detail);
    }

    public boolean failing() {
        return severity == Severity.FAIL;
    }
}
