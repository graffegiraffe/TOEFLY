package com.toefly.contentfactory.adapter.in.kafka;

import com.toefly.common.events.ToeflyListener;
import com.toefly.common.outbox.ProcessedEventGuard;
import com.toefly.contentfactory.application.port.in.AcceptGenerationUseCase;
import com.toefly.contentfactory.domain.job.GenerationOrigin;
import com.toefly.contentfactory.domain.job.GenerationPriority;
import com.toefly.contentfactory.domain.job.GenerationRequest;
import com.toefly.contentfactory.domain.task.Cefr;
import com.toefly.contentfactory.domain.task.TaskType;
import com.toefly.events.contentfactory.GenerationRequestedV1;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * The {@code generation-requested} command (docs/08 §8.1, consumer group {@code content-factory-generation}): only
 * accepts a job; the worker generates. A command for a type that is not generated (legacy, exercises before phase 15)
 * is logged and dropped.
 */
@Component
public class GenerationRequestedListener {

    private static final Logger log = LoggerFactory.getLogger(GenerationRequestedListener.class);
    static final String CONSUMER = "GenerationRequestedListener.accept";

    private final ProcessedEventGuard guard;
    private final AcceptGenerationUseCase intake;

    public GenerationRequestedListener(ProcessedEventGuard guard, AcceptGenerationUseCase intake) {
        this.guard = guard;
        this.intake = intake;
    }

    @ToeflyListener(
            id = "content-factory-generation",
            topics = "toefly.content-factory.generation-requested.v1",
            groupId = "content-factory-generation")
    void onRequested(ConsumerRecord<String, GenerationRequestedV1> record) {
        GenerationRequestedV1 event = record.value();
        if (event == null) {
            return;
        }
        guard.runOnce(
                record,
                CONSUMER,
                () -> request(event)
                        .ifPresentOrElse(
                                intake::accept,
                                () -> log.warn(
                                        "Dropped generation request {}: task type {} or origin {} is not generated",
                                        event.getRequestId(),
                                        event.getTaskType(),
                                        event.getOrigin())));
    }

    static Optional<GenerationRequest> request(GenerationRequestedV1 event) {
        Optional<TaskType> type = TaskType.parse(event.getTaskType());
        if (type.isEmpty() || "UNKNOWN".equals(event.getOrigin().name())) {
            return Optional.empty();
        }
        Double difficulty = event.getTargetDifficulty();
        return Optional.of(new GenerationRequest(
                event.getRequestId(),
                GenerationOrigin.valueOf(event.getOrigin().name()),
                "URGENT".equalsIgnoreCase(event.getPriority()) ? GenerationPriority.URGENT : GenerationPriority.NIGHTLY,
                type.get(),
                Math.max(1, Math.min(GenerationRequest.MAX_COUNT, event.getCount())),
                cefr(event.getTargetCefr()),
                difficulty == null ? null : Math.max(0, Math.min(1, difficulty)),
                event.getTopicArea(),
                List.copyOf(event.getSkillFocus()),
                event.getRequestedBy(),
                event.getDeadlineAt()));
    }

    static @org.jspecify.annotations.Nullable Cefr cefr(@org.jspecify.annotations.Nullable String level) {
        if (level == null) {
            return null;
        }
        try {
            return Cefr.valueOf(level.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException unknown) {
            return null;
        }
    }
}
