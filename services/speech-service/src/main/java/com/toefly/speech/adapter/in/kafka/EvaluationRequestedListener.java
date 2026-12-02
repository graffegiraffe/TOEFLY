package com.toefly.speech.adapter.in.kafka;

import com.toefly.common.events.ToeflyListener;
import com.toefly.common.outbox.ProcessedEventGuard;
import com.toefly.events.assessment.EvaluationRequestedV1;
import com.toefly.events.common.TaskType;
import com.toefly.speech.application.port.in.ProcessSpeakingEvaluationUseCase;
import com.toefly.speech.application.port.out.SpeechEventPublisherPort.Cause;
import java.util.List;
import java.util.Set;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.stereotype.Component;

/**
 * Speaking branch of {@code evaluation-requested}: STT and pronunciation for every recording (docs/04 §5.5). Writing
 * is graded by assessment-service.
 */
@Component
public class EvaluationRequestedListener {

    static final String CONSUMER = "EvaluationRequestedListener.speaking";
    private static final Set<TaskType> SPEAKING = Set.of(TaskType.LISTEN_AND_REPEAT, TaskType.TAKE_AN_INTERVIEW);

    private final ProcessedEventGuard guard;
    private final ProcessSpeakingEvaluationUseCase processing;

    public EvaluationRequestedListener(ProcessedEventGuard guard, ProcessSpeakingEvaluationUseCase processing) {
        this.guard = guard;
        this.processing = processing;
    }

    @ToeflyListener(
            id = "speech-evaluation-requested",
            topics = "toefly.assessment.evaluation-requested.v1",
            groupId = "speech-evaluation-workers")
    void onRequested(ConsumerRecord<String, EvaluationRequestedV1> record) {
        EvaluationRequestedV1 event = record.value();
        if (event == null || !SPEAKING.contains(event.getTaskType())) {
            return;
        }
        List<Integer> ordinals = event.getItemOrdinals() == null ? List.of() : event.getItemOrdinals();
        processing.process(
                event.getUserId(),
                event.getSubmissionId(),
                event.getTaskType().name(),
                event.getRecordingIds(),
                ordinals,
                event.getReferenceTexts(),
                Cause.of(event.getCorrelationId(), event.getEventId()),
                effect -> guard.runOnce(record, CONSUMER, effect));
    }
}
