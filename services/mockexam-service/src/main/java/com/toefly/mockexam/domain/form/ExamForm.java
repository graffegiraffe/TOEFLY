package com.toefly.mockexam.domain.form;

import com.toefly.mockexam.domain.exam.ExamKind;
import com.toefly.mockexam.domain.exam.NameUuids;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * Blueprint of a diagnostic or a mock exam (docs/03 §6.10, §9.1). {@code routerThreshold} — share of right answers of
 * the router that sends the learner to UPPER; {@code lowerPathMaxBand} — the band cap of the LOWER path (§9.4).
 */
public record ExamForm(
        UUID id,
        ExamKind kind,
        String version,
        BigDecimal routerThreshold,
        double lowerPathMaxBand,
        List<FormModule> modules) {

    public static final BigDecimal DEFAULT_ROUTER_THRESHOLD = new BigDecimal("0.60");
    public static final double LOWER_PATH_MAX_BAND = 5.0;

    public ExamForm {
        modules = List.copyOf(modules);
    }

    public static ExamForm of(ExamKind kind, String version, List<FormModule> modules) {
        return new ExamForm(
                NameUuids.of("toefly:mockexam:exam-form:" + kind + ":" + version),
                kind,
                version,
                DEFAULT_ROUTER_THRESHOLD,
                LOWER_PATH_MAX_BAND,
                modules);
    }
}
