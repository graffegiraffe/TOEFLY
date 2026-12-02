package com.toefly.assessment.application.service;

import static com.toefly.assessment.application.service.Fakes.INTERVIEW_ITEM_1;
import static com.toefly.assessment.application.service.Fakes.INTERVIEW_SET;
import static com.toefly.assessment.application.service.Fakes.REPEAT_ITEM_1;
import static com.toefly.assessment.application.service.Fakes.REPEAT_ITEM_2;
import static com.toefly.assessment.application.service.Fakes.REPEAT_SET;
import static com.toefly.assessment.application.service.Fakes.STUDENT_CALLER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.toefly.assessment.application.port.in.CreateSubmissionCommand;
import com.toefly.assessment.domain.submission.AttemptMode;
import com.toefly.assessment.domain.submission.Submission;
import com.toefly.assessment.domain.submission.SubmissionResponse;
import com.toefly.assessment.domain.submission.SubmissionRuleException;
import com.toefly.assessment.domain.submission.SubmissionStatus;
import com.toefly.assessment.domain.submission.TaskType;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("the Speaking loop: create, attach recordings, submit with evaluation-requested fields")
class SpeakingLoopScenarioTest {

    private final Fakes app = new Fakes();

    @Test
    @DisplayName("creates a Listen and Repeat draft without a model answer")
    void createsListenAndRepeat() {
        Submission submission = app.commands.create(
                STUDENT_CALLER, new CreateSubmissionCommand(REPEAT_SET, null, null, AttemptMode.PRACTICE));
        assertThat(submission.taskType()).isEqualTo(TaskType.LISTEN_AND_REPEAT);
        assertThat(submission.status()).isEqualTo(SubmissionStatus.DRAFT);
        assertThat(app.submissions.modelAnswer(submission.id())).isEmpty();
    }

    @Test
    @DisplayName("attachRecording stores the content ordinal and rejects an unknown item")
    void attachUsesContentOrdinal() {
        Submission submission = app.commands.create(
                STUDENT_CALLER, new CreateSubmissionCommand(REPEAT_SET, null, null, AttemptMode.PRACTICE));
        UUID recording = UUID.randomUUID();
        SubmissionResponse second =
                app.commands.attachRecording(STUDENT_CALLER, submission.id(), REPEAT_ITEM_2, recording, null);
        assertThat(second.itemOrdinal()).isEqualTo(3);
        assertThat(second.recordingId()).isEqualTo(recording);
        assertThatThrownBy(() -> app.commands.attachRecording(
                        STUDENT_CALLER, submission.id(), UUID.randomUUID(), UUID.randomUUID(), null))
                .isInstanceOf(SubmissionRuleException.class)
                .extracting(ex -> ((SubmissionRuleException) ex).code())
                .isEqualTo("not-found");
    }

    @Test
    @DisplayName("Listen and Repeat submit publishes recordingIds, ordinals and referenceTexts in order")
    void listenAndRepeatPublishesReferences() {
        Submission submission = app.commands.create(
                STUDENT_CALLER, new CreateSubmissionCommand(REPEAT_SET, null, null, AttemptMode.PRACTICE));
        UUID firstRecording = UUID.randomUUID();
        UUID secondRecording = UUID.randomUUID();
        app.commands.attachRecording(STUDENT_CALLER, submission.id(), REPEAT_ITEM_2, secondRecording, null);
        app.commands.attachRecording(STUDENT_CALLER, submission.id(), REPEAT_ITEM_1, firstRecording, null);
        app.commands.submit(STUDENT_CALLER, submission.id());

        Fakes.Published event = app.events.published.getFirst();
        assertThat(event.type()).isEqualTo("evaluation-requested");
        assertThat(event.recordingIds()).containsExactly(firstRecording, secondRecording);
        assertThat(event.itemOrdinals()).containsExactly(1, 3);
        assertThat(event.referenceTexts())
                .containsExactly("The books are on the table.", "Please return them tomorrow.");
    }

    @Test
    @DisplayName("Interview submit publishes recordings without referenceTexts")
    void interviewPublishesEmptyReferences() {
        Submission submission = app.commands.create(
                STUDENT_CALLER, new CreateSubmissionCommand(INTERVIEW_SET, null, null, AttemptMode.PRACTICE));
        UUID recording = UUID.randomUUID();
        app.commands.attachRecording(STUDENT_CALLER, submission.id(), INTERVIEW_ITEM_1, recording, null);
        app.commands.submit(STUDENT_CALLER, submission.id());

        Fakes.Published event = app.events.published.getFirst();
        assertThat(event.recordingIds()).containsExactly(recording);
        assertThat(event.itemOrdinals()).containsExactly(1);
        assertThat(event.referenceTexts()).isEmpty();
        assertThat(app.submissions.modelAnswer(submission.id())).isEmpty();
    }
}
