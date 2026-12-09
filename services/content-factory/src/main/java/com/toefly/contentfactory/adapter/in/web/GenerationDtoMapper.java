package com.toefly.contentfactory.adapter.in.web;

import com.toefly.contentfactory.adapter.in.web.dto.Cefr;
import com.toefly.contentfactory.adapter.in.web.dto.GenerationJobStatus;
import com.toefly.contentfactory.adapter.in.web.dto.GenerationJobSummary;
import com.toefly.contentfactory.adapter.in.web.dto.GenerationOrigin;
import com.toefly.contentfactory.adapter.in.web.dto.GenerationPriority;
import com.toefly.contentfactory.adapter.in.web.dto.GenerationSlot;
import com.toefly.contentfactory.adapter.in.web.dto.RecommendedStatus;
import com.toefly.contentfactory.adapter.in.web.dto.ReportVerdict;
import com.toefly.contentfactory.adapter.in.web.dto.SlotStatus;
import com.toefly.contentfactory.adapter.in.web.dto.StageResult;
import com.toefly.contentfactory.adapter.in.web.dto.TaskType;
import com.toefly.contentfactory.adapter.in.web.dto.ValidationReport;
import com.toefly.contentfactory.domain.difficulty.DifficultyEstimator;
import com.toefly.contentfactory.domain.job.GenerationJob;
import com.toefly.contentfactory.domain.job.GenerationRequest;
import com.toefly.contentfactory.domain.job.Slot;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import org.jspecify.annotations.Nullable;

/** Domain jobs and reports to the DTOs of content-factory.yaml. */
final class GenerationDtoMapper {

    private GenerationDtoMapper() {}

    static GenerationJobSummary summary(GenerationJob job) {
        GenerationRequest r = job.request();
        return new GenerationJobSummary()
                .jobId(job.id())
                .requestId(r.requestId())
                .origin(GenerationOrigin.fromValue(r.origin().name()))
                .priority(GenerationPriority.fromValue(r.priority().name()))
                .taskType(TaskType.fromValue(r.taskType().name()))
                .count(r.count())
                .published((int) job.published())
                .status(GenerationJobStatus.fromValue(job.status().name()))
                .targetCefr(
                        r.targetCefr() == null
                                ? null
                                : Cefr.fromValue(r.targetCefr().name()))
                .targetB(BigDecimal.valueOf(targetB(r)))
                .topicArea(r.topicArea())
                .requestedBy(r.requestedBy())
                .lastError(job.lastError())
                .createdAt(time(job.createdAt()))
                .updatedAt(time(job.updatedAt()))
                .finishedAt(time(job.finishedAt()));
    }

    static com.toefly.contentfactory.adapter.in.web.dto.GenerationJob job(GenerationJob job) {
        GenerationJobSummary s = summary(job);
        return new com.toefly.contentfactory.adapter.in.web.dto.GenerationJob()
                .jobId(s.getJobId())
                .requestId(s.getRequestId())
                .origin(s.getOrigin())
                .priority(s.getPriority())
                .taskType(s.getTaskType())
                .count(s.getCount())
                .published(s.getPublished())
                .status(s.getStatus())
                .targetCefr(s.getTargetCefr())
                .targetB(s.getTargetB())
                .topicArea(s.getTopicArea())
                .requestedBy(s.getRequestedBy())
                .lastError(s.getLastError())
                .createdAt(s.getCreatedAt())
                .updatedAt(s.getUpdatedAt())
                .finishedAt(s.getFinishedAt())
                .slots(job.slots().stream().map(GenerationDtoMapper::slot).toList())
                .promptVersion(job.promptVersion())
                .modelId(job.modelId())
                .nextRunAt(time(job.nextRunAt()));
    }

    static GenerationSlot slot(Slot slot) {
        return new GenerationSlot()
                .slot(slot.number())
                .status(SlotStatus.fromValue(slot.status().name()))
                .attempts(slot.attempts())
                .itemSetId(slot.itemSetId())
                .reportId(slot.reportId())
                .topic(slot.topic())
                .feedback(slot.feedback());
    }

    static ValidationReport report(com.toefly.contentfactory.domain.report.ValidationReport r) {
        return new ValidationReport()
                .reportId(r.id())
                .jobId(r.jobId())
                .slot(r.slot())
                .attempt(r.attempt())
                .verdict(ReportVerdict.fromValue(r.verdict().name()))
                .recommendedStatus(
                        r.recommendedStatus() == null ? null : RecommendedStatus.fromValue(r.recommendedStatus()))
                .solverAgreement(r.solverAgreement() == null ? null : BigDecimal.valueOf(r.solverAgreement()))
                .difficultyB(r.difficultyB() == null ? null : BigDecimal.valueOf(r.difficultyB()))
                .difficultyBasis(r.difficultyBasis())
                .model(r.model())
                .stages(r.stages().stream()
                        .map(s -> new StageResult(s.stage(), s.passed(), new java.util.LinkedHashMap<>(s.details())))
                        .toList())
                .draft(new java.util.LinkedHashMap<>(r.draft()))
                .payload(new java.util.LinkedHashMap<>(r.payload()))
                .createdAt(time(r.createdAt()));
    }

    static double targetB(GenerationRequest r) {
        return DifficultyEstimator.bTarget(
                r.targetDifficulty(),
                r.targetCefr() == null ? com.toefly.contentfactory.domain.task.Cefr.B2 : r.targetCefr());
    }

    static @Nullable OffsetDateTime time(@Nullable Instant instant) {
        return instant == null ? null : instant.atOffset(ZoneOffset.UTC);
    }
}
