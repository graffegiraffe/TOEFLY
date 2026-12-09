package com.toefly.notification.adapter.in.kafka;

import com.toefly.common.events.ToeflyListener;
import com.toefly.common.outbox.ProcessedEventGuard;
import com.toefly.events.common.WeekStatus;
import com.toefly.events.planning.RedistributedTaskV1;
import com.toefly.events.planning.WeekDraftGeneratedV1;
import com.toefly.events.planning.WeekPublishedV1;
import com.toefly.events.planning.WeekRebalancedV1;
import com.toefly.events.planning.WeekTaskCompletedV1;
import com.toefly.events.practice.TimeTrackedV1;
import com.toefly.notification.application.port.in.EventNotificationsUseCase;
import com.toefly.notification.application.port.in.EventNotificationsUseCase.EventRef;
import com.toefly.notification.application.port.in.EventNotificationsUseCase.WeekTask;
import com.toefly.notification.application.port.in.LearningProgressUseCase;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.stereotype.Component;

/** Weeks of planning-service and practice time: week notifications and the goal of the day. */
@Component
public class LearningEventsListener {

    private final ProcessedEventGuard guard;
    private final EventNotificationsUseCase notifications;
    private final LearningProgressUseCase progress;

    public LearningEventsListener(
            ProcessedEventGuard guard, EventNotificationsUseCase notifications, LearningProgressUseCase progress) {
        this.guard = guard;
        this.notifications = notifications;
        this.progress = progress;
    }

    @ToeflyListener(id = "notification-week-published", topics = "toefly.planning.week-published.v1")
    void onWeekPublished(ConsumerRecord<String, WeekPublishedV1> record) {
        WeekPublishedV1 event = record.value();
        if (event == null) {
            return;
        }
        List<WeekTask> tasks = event.getTasks().stream()
                .map(task -> new WeekTask(task.getWeekTaskId(), task.getLocalDate(), task.getEstimatedMinutes()))
                .toList();
        guard.runOnce(
                record,
                "LearningEventsListener.published",
                () -> notifications.weekPublished(
                        new EventRef(event.getEventId(), event.getOccurredAt()),
                        event.getUserId(),
                        event.getWeekId(),
                        event.getWeekNo(),
                        event.getDay1(),
                        event.getAutoPublished(),
                        tasks));
    }

    @ToeflyListener(id = "notification-week-draft", topics = "toefly.planning.week-draft-generated.v1")
    void onWeekDraft(ConsumerRecord<String, WeekDraftGeneratedV1> record) {
        WeekDraftGeneratedV1 event = record.value();
        if (event == null) {
            return;
        }
        guard.runOnce(
                record,
                "LearningEventsListener.draft",
                () -> notifications.weekDraftGenerated(
                        new EventRef(event.getEventId(), event.getOccurredAt()),
                        event.getUserId(),
                        event.getWeekId(),
                        event.getWeekNo(),
                        event.getStatus() == WeekStatus.AWAITING_TUTOR_APPROVAL,
                        event.getApprovalDeadline()));
    }

    @ToeflyListener(id = "notification-week-rebalanced", topics = "toefly.planning.week-rebalanced.v1")
    void onWeekRebalanced(ConsumerRecord<String, WeekRebalancedV1> record) {
        WeekRebalancedV1 event = record.value();
        if (event == null) {
            return;
        }
        Map<UUID, LocalDate> moved = new LinkedHashMap<>();
        for (RedistributedTaskV1 task : event.getRedistributedTo()) {
            moved.put(task.getWeekTaskId(), task.getLocalDate());
        }
        guard.runOnce(
                record,
                "LearningEventsListener.rebalanced",
                () -> notifications.weekRebalanced(
                        new EventRef(event.getEventId(), event.getOccurredAt()),
                        event.getUserId(),
                        event.getWeekNo(),
                        List.copyOf(event.getSkipped()),
                        moved));
    }

    @ToeflyListener(id = "notification-week-task-completed", topics = "toefly.planning.week-task-completed.v1")
    void onTaskCompleted(ConsumerRecord<String, WeekTaskCompletedV1> record) {
        WeekTaskCompletedV1 event = record.value();
        if (event == null) {
            return;
        }
        guard.runOnce(
                record,
                "LearningEventsListener.taskCompleted",
                () -> progress.taskCompleted(event.getUserId(), event.getWeekTaskId(), event.getLocalDate()));
    }

    @ToeflyListener(id = "notification-time-tracked", topics = "toefly.practice.time-tracked.v1")
    void onTimeTracked(ConsumerRecord<String, TimeTrackedV1> record) {
        TimeTrackedV1 event = record.value();
        if (event == null || event.getSuspicious()) {
            return;
        }
        guard.runOnce(
                record,
                "LearningEventsListener.timeTracked",
                () -> progress.timeTracked(event.getUserId(), event.getLocalDate(), event.getActiveSeconds()));
    }
}
