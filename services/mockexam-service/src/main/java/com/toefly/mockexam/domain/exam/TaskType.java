package com.toefly.mockexam.domain.exam;

import java.util.Arrays;
import java.util.Optional;

/** Task types of the TOEFL_2026 exam (docs/03 §4); legacy, grammar and vocabulary never enter an exam form. */
public enum TaskType {
    COMPLETE_THE_WORDS(Section.READING, true, false),
    READ_DAILY_LIFE(Section.READING, true, false),
    READ_ACADEMIC_PASSAGE(Section.READING, true, false),
    LISTEN_CHOOSE_RESPONSE(Section.LISTENING, true, true),
    LISTEN_CONVERSATION(Section.LISTENING, true, false),
    LISTEN_ANNOUNCEMENT(Section.LISTENING, true, false),
    LISTEN_ACADEMIC_TALK(Section.LISTENING, true, false),
    BUILD_A_SENTENCE(Section.WRITING, true, false),
    WRITE_EMAIL(Section.WRITING, false, false),
    WRITE_ACADEMIC_DISCUSSION(Section.WRITING, false, false),
    LISTEN_AND_REPEAT(Section.SPEAKING, false, false),
    TAKE_AN_INTERVIEW(Section.SPEAKING, false, false);

    /** Upper bound of a reply of LISTEN_CHOOSE_RESPONSE, seconds (docs/03 §4.4). */
    static final double CHOOSE_RESPONSE_AUDIO_SECONDS = 8;

    private final Section section;
    private final boolean closed;
    private final boolean independentItems;

    TaskType(Section section, boolean closed, boolean independentItems) {
        this.section = section;
        this.closed = closed;
        this.independentItems = independentItems;
    }

    public Section section() {
        return section;
    }

    /** Scored by practice-service; the others are productions graded by assessment-service. */
    public boolean closed() {
        return closed;
    }

    /** Items of the set are independent and an exam module takes them one by one (docs/03 §9.1). */
    public boolean independentItems() {
        return independentItems;
    }

    public static Optional<TaskType> parse(String name) {
        return Arrays.stream(values()).filter(type -> type.name().equals(name)).findFirst();
    }

    /**
     * Audio of the set, seconds. The published event carries no audio duration, so it is recovered from the ETS norm
     * of docs/03 §3.6: the norm is the audio plus a fixed answer time.
     */
    public double audioSeconds(double estimatedMinutes, int items) {
        double norm = estimatedMinutes * 60;
        return switch (this) {
            case LISTEN_CHOOSE_RESPONSE -> CHOOSE_RESPONSE_AUDIO_SECONDS * items;
            case LISTEN_CONVERSATION, LISTEN_ANNOUNCEMENT -> Math.max(0, norm - 60);
            case LISTEN_ACADEMIC_TALK -> Math.max(0, norm - 120);
            default -> 0;
        };
    }
}
