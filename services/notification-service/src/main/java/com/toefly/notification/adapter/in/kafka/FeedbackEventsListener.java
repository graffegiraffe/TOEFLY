package com.toefly.notification.adapter.in.kafka;

import com.toefly.common.events.ToeflyListener;
import com.toefly.common.outbox.ProcessedEventGuard;
import com.toefly.events.assessment.SubmissionEvaluatedV1;
import com.toefly.events.common.SubmissionStatus;
import com.toefly.events.mockexam.ExamCompletedV1;
import com.toefly.events.mockexam.ExamKind;
import com.toefly.events.tutoragent.ReengagementMessageCreatedV1;
import com.toefly.events.tutoragent.WeeklyReviewGeneratedV1;
import com.toefly.notification.application.port.in.EventNotificationsUseCase;
import com.toefly.notification.application.port.in.EventNotificationsUseCase.EventRef;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.stereotype.Component;

/** Results for the learner: evaluations, exams, weekly reviews and messages of Toefly Tutor. */
@Component
public class FeedbackEventsListener {

    private final ProcessedEventGuard guard;
    private final EventNotificationsUseCase notifications;

    public FeedbackEventsListener(ProcessedEventGuard guard, EventNotificationsUseCase notifications) {
        this.guard = guard;
        this.notifications = notifications;
    }

    @ToeflyListener(id = "notification-weekly-review", topics = "toefly.tutor-agent.weekly-review-generated.v1")
    void onWeeklyReview(ConsumerRecord<String, WeeklyReviewGeneratedV1> record) {
        WeeklyReviewGeneratedV1 event = record.value();
        if (event == null) {
            return;
        }
        guard.runOnce(
                record,
                "FeedbackEventsListener.weeklyReview",
                () -> notifications.weeklyReviewGenerated(
                        new EventRef(event.getEventId(), event.getOccurredAt()), event.getUserId(), event.getWeekNo()));
    }

    @ToeflyListener(id = "notification-reengagement", topics = "toefly.tutor-agent.reengagement-message-created.v1")
    void onReengagement(ConsumerRecord<String, ReengagementMessageCreatedV1> record) {
        ReengagementMessageCreatedV1 event = record.value();
        if (event == null) {
            return;
        }
        guard.runOnce(
                record,
                "FeedbackEventsListener.reengagement",
                () -> notifications.reengagementMessage(
                        new EventRef(event.getEventId(), event.getOccurredAt()),
                        event.getUserId(),
                        event.getTitle(),
                        event.getBody(),
                        event.getCtaLabel(),
                        event.getDeepLink()));
    }

    @ToeflyListener(id = "notification-submission-evaluated", topics = "toefly.assessment.submission-evaluated.v1")
    void onEvaluated(ConsumerRecord<String, SubmissionEvaluatedV1> record) {
        SubmissionEvaluatedV1 event = record.value();
        if (event == null) {
            return;
        }
        boolean evaluated = event.getStatus() == SubmissionStatus.EVALUATED && event.getExamSessionId() == null;
        guard.runOnce(
                record,
                "FeedbackEventsListener.evaluated",
                () -> notifications.submissionEvaluated(
                        new EventRef(event.getEventId(), event.getOccurredAt()),
                        event.getUserId(),
                        event.getSubmissionId(),
                        event.getTaskType().name(),
                        event.getRubricScore(),
                        evaluated));
    }

    @ToeflyListener(id = "notification-exam-completed", topics = "toefly.mockexam.exam-completed.v1")
    void onExamCompleted(ConsumerRecord<String, ExamCompletedV1> record) {
        ExamCompletedV1 event = record.value();
        if (event == null) {
            return;
        }
        guard.runOnce(
                record,
                "FeedbackEventsListener.exam",
                () -> notifications.examCompleted(
                        new EventRef(event.getEventId(), event.getOccurredAt()),
                        event.getUserId(),
                        event.getSessionId(),
                        event.getKind() == ExamKind.DIAGNOSTIC,
                        event.getOverall(),
                        event.getCefr(),
                        event.getComparable0to120()));
    }
}
