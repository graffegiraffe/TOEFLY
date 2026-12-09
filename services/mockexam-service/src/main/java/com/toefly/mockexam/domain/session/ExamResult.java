package com.toefly.mockexam.domain.session;

import com.toefly.mockexam.domain.exam.ExamKind;
import com.toefly.mockexam.domain.exam.TaskType;
import com.toefly.mockexam.domain.scoring.Bands;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * {@code ExamResult} (docs/03 §6.10, INV-EXM-06): created once every module is submitted; while Writing or Speaking
 * wait for their evaluations those sections are PENDING and {@code overall} is {@code null} (AC-12.03.3).
 */
public record ExamResult(
        UUID sessionId,
        UUID userId,
        ExamKind kind,
        List<SectionResult> sections,
        @Nullable Double overall,
        List<TaskType> weakTaskTypes) {

    public ExamResult {
        sections = List.copyOf(sections);
        weakTaskTypes = List.copyOf(weakTaskTypes);
    }

    /** {@code true} while a section is PENDING. */
    public boolean provisional() {
        return sections.stream().anyMatch(s -> s.status() == SectionStatus.PENDING);
    }

    public @Nullable String cefr() {
        return overall == null ? null : Bands.cefr(overall);
    }

    public @Nullable Integer comparable0to120() {
        return overall == null ? null : Bands.comparable0to120(overall);
    }
}
