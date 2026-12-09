package com.toefly.classroom.domain.comment;

import com.toefly.classroom.domain.shared.DomainRuleException;
import com.toefly.classroom.domain.shared.Texts;
import org.jspecify.annotations.Nullable;

/** A range of the text of a work version (AC-25.01.1) with the quoted fragment for display. */
public record Anchor(int start, int end, @Nullable String quote) {

    public static final int QUOTE_LENGTH = 500;

    public Anchor {
        if (start < 0 || end <= start) {
            throw new DomainRuleException("validation-failed", "anchor needs 0 <= start < end.");
        }
        if (quote != null) {
            String cleaned = Texts.clean(quote);
            quote = cleaned.isEmpty()
                    ? null
                    : cleaned.length() > QUOTE_LENGTH ? cleaned.substring(0, QUOTE_LENGTH) : cleaned;
        }
    }
}
