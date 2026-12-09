package com.toefly.classroom.domain.shared;

import org.jspecify.annotations.Nullable;

/** Plain-text inputs: stripped, control characters other than line breaks and tabs removed (T-F5-03). */
public final class Texts {

    private Texts() {}

    public static String clean(String text) {
        StringBuilder cleaned = new StringBuilder(text.length());
        text.codePoints()
                .filter(c -> c == '\n' || c == '\t' || !Character.isISOControl(c))
                .forEach(cleaned::appendCodePoint);
        return cleaned.toString().strip();
    }

    /** {@code null} for a missing or blank text. */
    public static @Nullable String optional(@Nullable String text, int max, String field) {
        if (text == null) {
            return null;
        }
        String cleaned = clean(text);
        if (cleaned.isEmpty()) {
            return null;
        }
        if (cleaned.length() > max) {
            throw new DomainRuleException("validation-failed", field + " is longer than " + max + " characters.");
        }
        return cleaned;
    }

    public static String required(@Nullable String text, int max, String field) {
        String cleaned = optional(text, max, field);
        if (cleaned == null) {
            throw new DomainRuleException("validation-failed", field + " must not be blank.");
        }
        return cleaned;
    }
}
