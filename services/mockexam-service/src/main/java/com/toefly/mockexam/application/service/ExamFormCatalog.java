package com.toefly.mockexam.application.service;

import com.toefly.mockexam.domain.exam.ExamKind;
import com.toefly.mockexam.domain.form.ExamForm;
import com.toefly.mockexam.domain.form.ExamForms;
import java.util.List;
import org.springframework.stereotype.Component;

/** The forms in use: the demo diagnostic replaces the full one only in the demo profile (docs/12 stage 7). */
@Component
class ExamFormCatalog {

    private final ExamSettings settings;

    ExamFormCatalog(ExamSettings settings) {
        this.settings = settings;
    }

    ExamForm active(ExamKind kind) {
        return switch (kind) {
            case MOCK_EXAM -> ExamForms.mockExam();
            case DIAGNOSTIC -> settings.demoForms() ? ExamForms.demoDiagnostic() : ExamForms.diagnostic();
        };
    }

    List<ExamForm> active() {
        return List.of(active(ExamKind.DIAGNOSTIC), active(ExamKind.MOCK_EXAM));
    }
}
