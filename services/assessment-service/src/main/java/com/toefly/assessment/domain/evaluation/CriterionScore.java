package com.toefly.assessment.domain.evaluation;

/** Level 0–5 of one rubric criterion with a one-sentence note (docs/06-ai-agent.md §5.4.3). */
public record CriterionScore(String criterion, int level, String note) {

    public static final java.util.List<String> WRITING = java.util.List.of(
            "taskAchievement", "development", "organization", "languageRange", "accuracy", "conventions");

    /** Listen and Repeat rubric labels (docs/12 phase 6 decision 6). */
    public static final java.util.List<String> LISTEN_AND_REPEAT = java.util.List.of("accuracy", "pronunciation");

    /** Take an Interview rubric labels (docs/12 phase 6 decision 6). */
    public static final java.util.List<String> TAKE_AN_INTERVIEW =
            java.util.List.of("delivery", "languageUse", "topicDevelopment");

    public CriterionScore {
        if (level < 0 || level > 5) {
            throw new IllegalArgumentException("criterion level is 0..5: " + level);
        }
    }
}
