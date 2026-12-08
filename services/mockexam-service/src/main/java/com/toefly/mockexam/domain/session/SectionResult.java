package com.toefly.mockexam.domain.session;

import com.toefly.mockexam.domain.exam.ModuleLevel;
import com.toefly.mockexam.domain.exam.Section;
import org.jspecify.annotations.Nullable;

/** Result of a section: band 1–6, the raw path score and the second-stage level of Reading and Listening. */
public record SectionResult(
        Section section,
        SectionStatus status,
        @Nullable Double band,
        @Nullable Double rawScore,
        @Nullable Double maxScore,
        @Nullable ModuleLevel level,
        @Nullable Double theta,
        long timeSpentSeconds) {}
