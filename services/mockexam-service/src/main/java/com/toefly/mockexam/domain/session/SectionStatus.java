package com.toefly.mockexam.domain.session;

/** Status of a section in the result; {@code SKIPPED} — «Skip speaking» of the diagnostic (AC-03.01.4). */
public enum SectionStatus {
    SCORED,
    PENDING,
    SKIPPED
}
