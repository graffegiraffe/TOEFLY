package com.toefly.contentfactory.domain.task;

import java.util.Locale;
import java.util.Optional;

/**
 * The task types content-factory generates: the twelve exam types of {@code TOEFL_2026} (docs/00-README.md §5.1).
 * Legacy types are never generated; grammar and vocabulary exercises follow in phase 15 (docs/12, stage 9,
 * decision 2).
 */
public enum TaskType {
    COMPLETE_THE_WORDS(Section.READING, SolveKind.WORDS, 180, "reading.complete_the_words"),
    READ_DAILY_LIFE(Section.READING, SolveKind.CHOICE, 0, null),
    READ_ACADEMIC_PASSAGE(Section.READING, SolveKind.CHOICE, 0, null),
    LISTEN_CHOOSE_RESPONSE(Section.LISTENING, SolveKind.CHOICE, 0, "listening.choose_response"),
    LISTEN_CONVERSATION(Section.LISTENING, SolveKind.CHOICE, 0, null),
    LISTEN_ANNOUNCEMENT(Section.LISTENING, SolveKind.CHOICE, 0, null),
    LISTEN_ACADEMIC_TALK(Section.LISTENING, SolveKind.CHOICE, 0, null),
    BUILD_A_SENTENCE(Section.WRITING, SolveKind.ORDER, 0, "writing.build_a_sentence"),
    WRITE_EMAIL(Section.WRITING, SolveKind.NONE, 420, "writing.email"),
    WRITE_ACADEMIC_DISCUSSION(Section.WRITING, SolveKind.NONE, 600, "writing.academic_discussion"),
    LISTEN_AND_REPEAT(Section.SPEAKING, SolveKind.NONE, 0, "speaking.listen_and_repeat"),
    TAKE_AN_INTERVIEW(Section.SPEAKING, SolveKind.NONE, 0, "speaking.interview");

    private final Section section;
    private final SolveKind solveKind;
    private final int fixedSeconds;
    private final String skillTag;

    TaskType(Section section, SolveKind solveKind, int fixedSeconds, String skillTag) {
        this.section = section;
        this.solveKind = solveKind;
        this.fixedSeconds = fixedSeconds;
        this.skillTag = skillTag;
    }

    public Section section() {
        return section;
    }

    public SolveKind solveKind() {
        return solveKind;
    }

    /** Whether the stimulus is heard: the audio refs are TTS without a url until speech-service speaks them. */
    public boolean spoken() {
        return section == Section.LISTENING || section == Section.SPEAKING;
    }

    public boolean open() {
        return solveKind == SolveKind.NONE;
    }

    /** Key of the generation prompt in the ai-gateway registry (docs/08 §8.9). */
    public String promptKey() {
        return "factory.generate." + name();
    }

    /**
     * The skill tag of the set: a fixed one for the types without subskills, otherwise {@code section.subskill}
     * (as the seed tags them, {@code reading.inference}).
     */
    public String skillTag(String subskill) {
        if (skillTag != null) {
            return skillTag;
        }
        return section.name().toLowerCase(Locale.ROOT) + "." + subskill.toLowerCase(Locale.ROOT);
    }

    public boolean hasFixedSkill() {
        return skillTag != null;
    }

    /** Seconds of the task when they do not depend on the items (Writing timers). */
    public int fixedSeconds() {
        return fixedSeconds;
    }

    public static Optional<TaskType> parse(String name) {
        try {
            return Optional.of(valueOf(name));
        } catch (IllegalArgumentException | NullPointerException unknown) {
            return Optional.empty();
        }
    }
}
