package com.toefly.mockexam.domain.form;

import static com.toefly.mockexam.domain.exam.TaskType.BUILD_A_SENTENCE;
import static com.toefly.mockexam.domain.exam.TaskType.COMPLETE_THE_WORDS;
import static com.toefly.mockexam.domain.exam.TaskType.LISTEN_ACADEMIC_TALK;
import static com.toefly.mockexam.domain.exam.TaskType.LISTEN_AND_REPEAT;
import static com.toefly.mockexam.domain.exam.TaskType.LISTEN_ANNOUNCEMENT;
import static com.toefly.mockexam.domain.exam.TaskType.LISTEN_CHOOSE_RESPONSE;
import static com.toefly.mockexam.domain.exam.TaskType.LISTEN_CONVERSATION;
import static com.toefly.mockexam.domain.exam.TaskType.READ_ACADEMIC_PASSAGE;
import static com.toefly.mockexam.domain.exam.TaskType.READ_DAILY_LIFE;
import static com.toefly.mockexam.domain.exam.TaskType.TAKE_AN_INTERVIEW;
import static com.toefly.mockexam.domain.exam.TaskType.WRITE_ACADEMIC_DISCUSSION;
import static com.toefly.mockexam.domain.exam.TaskType.WRITE_EMAIL;

import com.toefly.mockexam.domain.exam.ExamKind;
import com.toefly.mockexam.domain.exam.ModuleLevel;
import com.toefly.mockexam.domain.exam.Section;
import java.util.List;

/**
 * The forms of the TOEFL_2026 format (docs/03 §9.1, AC-03.01.1). Forms are code; the service writes them to
 * {@code exam_form} at start so that sessions can reference them.
 */
public final class ExamForms {

    /** Version of the short diagnostic of the {@code demo} profile (docs/12, phase 7, decision 3). */
    public static final String DEMO = "demo";

    private ExamForms() {}

    public static List<ExamForm> all() {
        return List.of(mockExam(), diagnostic(), demoDiagnostic());
    }

    /** Full mock exam with the two-stage Reading and Listening. */
    public static ExamForm mockExam() {
        return ExamForm.of(
                ExamKind.MOCK_EXAM,
                "1",
                List.of(
                        new FormModule(
                                Section.READING,
                                ModuleLevel.ROUTER,
                                List.of(
                                        Slot.sets(COMPLETE_THE_WORDS, 1),
                                        Slot.setOf(READ_DAILY_LIFE, 2),
                                        Slot.setOf(READ_DAILY_LIFE, 3),
                                        Slot.sets(READ_ACADEMIC_PASSAGE, 1)),
                                20,
                                11 * 60),
                        new FormModule(
                                Section.READING,
                                ModuleLevel.LOWER,
                                List.of(
                                        Slot.sets(COMPLETE_THE_WORDS, 1),
                                        Slot.setOf(READ_DAILY_LIFE, 2),
                                        Slot.setOf(READ_DAILY_LIFE, 3)),
                                15,
                                9 * 60),
                        new FormModule(
                                Section.READING,
                                ModuleLevel.UPPER,
                                List.of(Slot.sets(COMPLETE_THE_WORDS, 1), Slot.sets(READ_ACADEMIC_PASSAGE, 1)),
                                15,
                                9 * 60),
                        new FormModule(
                                Section.LISTENING,
                                ModuleLevel.ROUTER,
                                List.of(
                                        Slot.items(LISTEN_CHOOSE_RESPONSE, 9),
                                        Slot.sets(LISTEN_CONVERSATION, 2),
                                        Slot.sets(LISTEN_ANNOUNCEMENT, 1),
                                        Slot.sets(LISTEN_ACADEMIC_TALK, 2)),
                                23,
                                9 * 60),
                        new FormModule(
                                Section.LISTENING,
                                ModuleLevel.LOWER,
                                List.of(
                                        Slot.items(LISTEN_CHOOSE_RESPONSE, 4),
                                        Slot.sets(LISTEN_CONVERSATION, 2),
                                        Slot.sets(LISTEN_ANNOUNCEMENT, 2)),
                                12,
                                7 * 60),
                        new FormModule(
                                Section.LISTENING,
                                ModuleLevel.UPPER,
                                List.of(
                                        Slot.items(LISTEN_CHOOSE_RESPONSE, 4),
                                        Slot.sets(LISTEN_CONVERSATION, 1),
                                        Slot.sets(LISTEN_ANNOUNCEMENT, 1),
                                        Slot.sets(LISTEN_ACADEMIC_TALK, 1)),
                                12,
                                11 * 60),
                        new FormModule(
                                Section.WRITING,
                                null,
                                List.of(
                                        Slot.sets(BUILD_A_SENTENCE, 1),
                                        Slot.sets(WRITE_EMAIL, 1),
                                        Slot.sets(WRITE_ACADEMIC_DISCUSSION, 1)),
                                12,
                                23 * 60),
                        new FormModule(
                                Section.SPEAKING,
                                null,
                                List.of(Slot.sets(LISTEN_AND_REPEAT, 1), Slot.sets(TAKE_AN_INTERVIEW, 1)),
                                11,
                                8 * 60)));
    }

    /** The 25-minute linear diagnostic (AC-03.01.1). */
    public static ExamForm diagnostic() {
        return ExamForm.of(
                ExamKind.DIAGNOSTIC,
                "1",
                List.of(
                        new FormModule(
                                Section.READING,
                                null,
                                List.of(
                                        Slot.sets(COMPLETE_THE_WORDS, 1),
                                        Slot.setOf(READ_DAILY_LIFE, 3),
                                        Slot.sets(READ_ACADEMIC_PASSAGE, 1)),
                                18,
                                7 * 60),
                        new FormModule(
                                Section.LISTENING,
                                null,
                                List.of(
                                        Slot.items(LISTEN_CHOOSE_RESPONSE, 4),
                                        Slot.sets(LISTEN_CONVERSATION, 1),
                                        Slot.sets(LISTEN_ACADEMIC_TALK, 1)),
                                10,
                                6 * 60),
                        new FormModule(
                                Section.WRITING,
                                null,
                                List.of(Slot.subset(BUILD_A_SENTENCE, 1, 2, 3, 4), Slot.sets(WRITE_EMAIL, 1)),
                                5,
                                9 * 60),
                        new FormModule(
                                Section.SPEAKING,
                                null,
                                List.of(
                                        Slot.subset(LISTEN_AND_REPEAT, 1, 3, 5, 7),
                                        Slot.subset(TAKE_AN_INTERVIEW, 1, 4)),
                                6,
                                3 * 60)));
    }

    /** Diagnostic of the demo profile: three questions a section (docs/12, phase 7, decision 3). */
    public static ExamForm demoDiagnostic() {
        return ExamForm.of(
                ExamKind.DIAGNOSTIC,
                DEMO,
                List.of(
                        new FormModule(
                                Section.READING, null, List.of(Slot.subset(READ_DAILY_LIFE, 1, 2, 3)), 3, 3 * 60),
                        new FormModule(
                                Section.LISTENING, null, List.of(Slot.items(LISTEN_CHOOSE_RESPONSE, 3)), 3, 2 * 60),
                        new FormModule(
                                Section.WRITING,
                                null,
                                List.of(Slot.subset(BUILD_A_SENTENCE, 1, 2), Slot.sets(WRITE_EMAIL, 1)),
                                3,
                                9 * 60),
                        new FormModule(
                                Section.SPEAKING,
                                null,
                                List.of(Slot.subset(LISTEN_AND_REPEAT, 1, 2), Slot.subset(TAKE_AN_INTERVIEW, 1)),
                                3,
                                2 * 60)));
    }
}
