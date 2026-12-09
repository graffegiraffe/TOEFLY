package com.toefly.mockexam.adapter.out.messaging;

import com.toefly.common.outbox.IntegrationEvent;
import com.toefly.common.outbox.IntegrationEventPublisher;
import com.toefly.events.common.TaskType;
import com.toefly.events.mockexam.ExamCompletedV1;
import com.toefly.events.mockexam.ExamKind;
import com.toefly.events.mockexam.ExamModuleLevel;
import com.toefly.events.mockexam.ExamSection;
import com.toefly.events.mockexam.ExamSectionScore;
import com.toefly.mockexam.application.port.out.ExamEventPublisherPort;
import com.toefly.mockexam.domain.session.ExamResult;
import com.toefly.mockexam.domain.session.ExamSession;
import com.toefly.mockexam.domain.session.SectionResult;
import com.toefly.mockexam.domain.session.SectionStatus;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** {@code toefly.mockexam.exam-completed.v1} through the transactional outbox (docs/05 §6.9). */
@Component
public class OutboxExamEventPublisherAdapter implements ExamEventPublisherPort {

    static final String EXAM_COMPLETED = "toefly.mockexam.exam-completed.v1";

    private final IntegrationEventPublisher publisher;
    private final Clock clock;

    public OutboxExamEventPublisherAdapter(IntegrationEventPublisher publisher, Clock clock) {
        this.publisher = publisher;
        this.clock = clock;
    }

    @Override
    public void examCompleted(ExamSession session, ExamResult result) {
        UUID eventId = UUID.randomUUID();
        Instant now = clock.instant();
        Instant completedAt = Objects.requireNonNullElse(session.completedAt(), now);
        ExamCompletedV1 payload = ExamCompletedV1.newBuilder()
                .setEventId(eventId)
                .setOccurredAt(now)
                .setUserId(session.userId())
                .setCorrelationId(null)
                .setCausationId(null)
                .setSessionId(session.id())
                .setKind(ExamKind.valueOf(session.kind().name()))
                .setWeekTaskId(session.weekTaskId())
                .setSections(result.sections().stream().map(this::section).toList())
                .setOverall(result.overall())
                .setCefr(result.cefr())
                .setComparable0to120(result.comparable0to120())
                .setWeakTaskTypes(result.weakTaskTypes().stream()
                        .map(type -> TaskType.valueOf(type.name()))
                        .toList())
                .setStartedAt(session.startedAt())
                .setCompletedAt(completedAt)
                .build();
        publisher.publish(new IntegrationEvent(
                eventId,
                EXAM_COMPLETED,
                "ExamSession",
                session.id().toString(),
                session.userId().toString(),
                "exam-sessions/" + session.id(),
                now,
                session.userId(),
                null,
                null,
                payload));
    }

    private ExamSectionScore section(SectionResult section) {
        return ExamSectionScore.newBuilder()
                .setSection(ExamSection.valueOf(section.section().name()))
                .setBand(section.band())
                .setLevel(
                        section.level() == null
                                ? null
                                : ExamModuleLevel.valueOf(section.level().name()))
                .setPathRaw(section.rawScore())
                .setPathMax(section.maxScore())
                .setSkipped(section.status() == SectionStatus.SKIPPED)
                .build();
    }
}
