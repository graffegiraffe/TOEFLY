package com.toefly.assessment.domain.submission;

/** Open task types that make a submission (docs/00-README.md §5.1). */
public enum TaskType {
    WRITE_EMAIL("ETS_EMAIL_V1", "WRITING", 7 * 60),
    WRITE_ACADEMIC_DISCUSSION("ETS_DISCUSSION_V1", "WRITING", 10 * 60),
    LISTEN_AND_REPEAT("ETS_REPEAT_V1", "SPEAKING", 0),
    TAKE_AN_INTERVIEW("ETS_INTERVIEW_V1", "SPEAKING", 0);

    private final String rubricId;
    private final String section;
    private final int timeLimitSeconds;

    TaskType(String rubricId, String section, int timeLimitSeconds) {
        this.rubricId = rubricId;
        this.section = section;
        this.timeLimitSeconds = timeLimitSeconds;
    }

    public String rubricId() {
        return rubricId;
    }

    public int timeLimitSeconds() {
        return timeLimitSeconds;
    }

    public String section() {
        return section;
    }

    public boolean speaking() {
        return section.equals("SPEAKING");
    }

    public boolean writing() {
        return section.equals("WRITING");
    }

    public static boolean supports(String name) {
        for (TaskType type : values()) {
            if (type.name().equals(name)) {
                return true;
            }
        }
        return false;
    }
}
