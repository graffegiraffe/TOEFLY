package com.toefly.assessment.application.port.out;

import com.toefly.assessment.domain.grading.PassOutput;
import java.util.Optional;

/** ai-gateway for the grader; every failure that is not a valid answer is {@link AiUnavailableException}. */
public interface AiGradingPort {

    PassOutput grade(GradingRequest request);

    /**
     * {@code REPEAT_MEANING_CHECK} for Listen and Repeat content substitutions. Empty means the caller should keep
     * its heuristic (form/function-only or high word accuracy).
     */
    default Optional<Boolean> checkMeaning(MeaningCheckRequest request) {
        return Optional.empty();
    }
}
