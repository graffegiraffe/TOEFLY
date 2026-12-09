package com.toefly.mockexam.application.service;

import com.toefly.mockexam.domain.exam.ExamKind;

/**
 * Settings of the exam flow: the module timer multiplier ({@code toefly.mockexam.timer-scale}, 1.0 outside the
 * {@code demo} profile) and whether the short demo diagnostic replaces the full one (docs/12 stage 7, decision 3). The
 * demo diagnostic has demo timings of its own, so the multiplier does not shorten it further.
 */
public record ExamSettings(double timerScale, boolean demoForms) {

    public ExamSettings {
        if (timerScale <= 0) {
            throw new IllegalArgumentException("timerScale must be positive");
        }
    }

    public double timerScale(ExamKind kind) {
        return kind == ExamKind.DIAGNOSTIC && demoForms ? 1.0 : timerScale;
    }
}
