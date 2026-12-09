package com.toefly.mockexam.adapter.in.web;

import com.toefly.mockexam.adapter.in.web.dto.ExamAttempt;
import com.toefly.mockexam.adapter.in.web.dto.ExamKind;
import com.toefly.mockexam.adapter.in.web.dto.ExamModule;
import com.toefly.mockexam.adapter.in.web.dto.ExamModuleLevel;
import com.toefly.mockexam.adapter.in.web.dto.ExamModuleStage;
import com.toefly.mockexam.adapter.in.web.dto.ExamModuleStatus;
import com.toefly.mockexam.adapter.in.web.dto.ExamModuleSummary;
import com.toefly.mockexam.adapter.in.web.dto.ExamProductionTask;
import com.toefly.mockexam.adapter.in.web.dto.ExamResult;
import com.toefly.mockexam.adapter.in.web.dto.ExamSession;
import com.toefly.mockexam.adapter.in.web.dto.ExamSessionStatus;
import com.toefly.mockexam.adapter.in.web.dto.Section;
import com.toefly.mockexam.adapter.in.web.dto.SectionResult;
import com.toefly.mockexam.adapter.in.web.dto.SectionResultStatus;
import com.toefly.mockexam.adapter.in.web.dto.TaskType;
import com.toefly.mockexam.application.port.in.ExamResultUseCase.ResultView;
import com.toefly.mockexam.application.port.in.ExamSessionUseCase.ModuleView;
import com.toefly.mockexam.domain.scoring.Bands;
import com.toefly.mockexam.domain.session.SessionModule;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** Domain → DTO of {@code mockexam-service.yaml}. */
@Component
class ExamDtoMapper {

    private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() {};

    private final JsonMapper json;

    ExamDtoMapper(JsonMapper json) {
        this.json = json;
    }

    ExamSession session(com.toefly.mockexam.domain.session.ExamSession session, double timerScale) {
        return new ExamSession()
                .sessionId(session.id())
                .userId(session.userId())
                .kind(ExamKind.fromValue(session.kind().name()))
                .status(ExamSessionStatus.fromValue(session.status().name()))
                .weekTaskId(session.weekTaskId())
                .startedAt(required(session.startedAt()))
                .completedAt(time(session.completedAt()))
                .currentModuleId(session.current().map(SessionModule::id).orElse(null))
                .currentSection(session.currentSection()
                        .map(section -> Section.fromValue(section.name()))
                        .orElse(null))
                .modules(session.modules().stream()
                        .map(module -> summary(module, timerScale))
                        .toList());
    }

    ExamModule module(ModuleView view, double timerScale) {
        SessionModule module = view.module();
        return new ExamModule()
                .moduleId(module.id())
                .sessionId(view.session().id())
                .kind(ExamKind.fromValue(view.session().kind().name()))
                .section(Section.fromValue(module.section().name()))
                .stage(ExamModuleStage.fromValue(module.stage().name()))
                .status(ExamModuleStatus.fromValue(module.status().name()))
                .timeLimitSeconds(module.timeLimitSeconds(timerScale))
                .startedAt(required(Objects.requireNonNull(module.startedAt(), "startedAt")))
                .deadlineAt(required(Objects.requireNonNull(module.deadlineAt(), "deadlineAt")))
                .serverTime(required(view.serverTime()))
                .attempts(view.attempts().stream()
                        .map(attempt -> new ExamAttempt()
                                .attemptId(attempt.attemptId())
                                .itemSetId(attempt.itemSetId())
                                .taskType(TaskType.fromValue(attempt.taskType().name()))
                                .attempt(json.convertValue(attempt.attempt(), MAP)))
                        .toList())
                .productions(view.productions().stream()
                        .map(task -> new ExamProductionTask()
                                .itemSetId(task.itemSetId())
                                .itemSetVersion(task.itemSetVersion())
                                .taskType(TaskType.fromValue(task.taskType().name()))
                                .itemOrdinals(task.itemOrdinals())
                                .submissionId(null))
                        .toList());
    }

    ExamResult result(ResultView view) {
        com.toefly.mockexam.domain.session.ExamResult result = view.result();
        String cefr = result.cefr();
        return new ExamResult()
                .sessionId(result.sessionId())
                .kind(ExamKind.fromValue(result.kind().name()))
                .status(ExamSessionStatus.fromValue(view.status().name()))
                .provisional(result.provisional())
                .sections(result.sections().stream().map(this::section).toList())
                .overall(decimal(result.overall()))
                .cefr(cefr == null ? null : ExamResult.CefrEnum.fromValue(cefr))
                .comparable0to120(result.comparable0to120())
                .startedAt(time(view.startedAt()))
                .completedAt(time(view.completedAt()));
    }

    private SectionResult section(com.toefly.mockexam.domain.session.SectionResult section) {
        Double band = section.band();
        return new SectionResult()
                .section(Section.fromValue(section.section().name()))
                .status(SectionResultStatus.fromValue(section.status().name()))
                .band(decimal(band))
                .cefr(band == null ? null : SectionResult.CefrEnum.fromValue(Bands.cefr(band)))
                .rawScore(decimal(section.rawScore()))
                .maxScore(decimal(section.maxScore()))
                .level(
                        section.level() == null
                                ? null
                                : ExamModuleLevel.fromValue(section.level().name()))
                .timeSpentSeconds((int) section.timeSpentSeconds());
    }

    private static ExamModuleSummary summary(SessionModule module, double timerScale) {
        return new ExamModuleSummary()
                .moduleId(module.id())
                .section(Section.fromValue(module.section().name()))
                .stage(ExamModuleStage.fromValue(module.stage().name()))
                .status(ExamModuleStatus.fromValue(module.status().name()))
                .timeLimitSeconds(module.timeLimitSeconds(timerScale))
                .startedAt(time(module.startedAt()))
                .deadlineAt(time(module.deadlineAt()))
                .submittedAt(time(module.submittedAt()));
    }

    private static @Nullable BigDecimal decimal(@Nullable Double value) {
        return value == null ? null : BigDecimal.valueOf(value);
    }

    static OffsetDateTime required(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }

    private static @Nullable OffsetDateTime time(@Nullable Instant instant) {
        return instant == null ? null : required(instant);
    }
}
