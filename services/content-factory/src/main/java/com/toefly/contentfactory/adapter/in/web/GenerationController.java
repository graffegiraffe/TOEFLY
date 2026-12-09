package com.toefly.contentfactory.adapter.in.web;

import com.toefly.contentfactory.adapter.in.web.api.GenerationApi;
import com.toefly.contentfactory.adapter.in.web.dto.AdminGenerationRequest;
import com.toefly.contentfactory.adapter.in.web.dto.GenerationJob;
import com.toefly.contentfactory.adapter.in.web.dto.GenerationJobPage;
import com.toefly.contentfactory.adapter.in.web.dto.GenerationJobStatus;
import com.toefly.contentfactory.adapter.in.web.dto.TaskType;
import com.toefly.contentfactory.adapter.in.web.dto.ValidationReport;
import com.toefly.contentfactory.application.port.in.AcceptGenerationUseCase;
import com.toefly.contentfactory.application.port.in.GenerationAdminUseCase;
import com.toefly.contentfactory.domain.job.GenerationOrigin;
import com.toefly.contentfactory.domain.job.GenerationPriority;
import com.toefly.contentfactory.domain.job.GenerationRequest;
import com.toefly.contentfactory.domain.task.Cefr;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.RestController;

/** Generation jobs for administrators (docs/05 §6.3). */
@RestController
@PreAuthorize("hasRole('ADMIN')")
public class GenerationController implements GenerationApi {

    private final AcceptGenerationUseCase intake;
    private final GenerationAdminUseCase admin;

    public GenerationController(AcceptGenerationUseCase intake, GenerationAdminUseCase admin) {
        this.intake = intake;
        this.admin = admin;
    }

    @Override
    public ResponseEntity<GenerationJob> requestGeneration(UUID idempotencyKey, AdminGenerationRequest body) {
        var job = intake.accept(new GenerationRequest(
                idempotencyKey,
                GenerationOrigin.ADMIN,
                body.getPriority() == null
                        ? GenerationPriority.NIGHTLY
                        : GenerationPriority.valueOf(body.getPriority().name()),
                com.toefly.contentfactory.domain.task.TaskType.valueOf(
                        body.getTaskType().name()),
                body.getCount(),
                body.getTargetCefr() == null
                        ? null
                        : Cefr.valueOf(body.getTargetCefr().name()),
                body.getTargetDifficulty() == null
                        ? null
                        : body.getTargetDifficulty().doubleValue(),
                body.getTopicArea(),
                List.of(),
                caller(),
                null));
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(GenerationDtoMapper.job(job));
    }

    @Override
    public ResponseEntity<GenerationJobPage> listGenerationJobs(
            @Nullable GenerationJobStatus status, @Nullable TaskType taskType, @Nullable String cursor, Integer limit) {
        var page = admin.jobs(
                status == null ? null : com.toefly.contentfactory.domain.job.GenerationJobStatus.valueOf(status.name()),
                taskType == null ? null : com.toefly.contentfactory.domain.task.TaskType.valueOf(taskType.name()),
                cursor,
                limit == null ? 20 : limit);
        return ResponseEntity.ok(new GenerationJobPage()
                .items(page.items().stream().map(GenerationDtoMapper::summary).toList())
                .nextCursor(page.nextCursor()));
    }

    @Override
    public ResponseEntity<GenerationJob> getGenerationJob(UUID jobId) {
        return ResponseEntity.ok(GenerationDtoMapper.job(admin.job(jobId)));
    }

    @Override
    public ResponseEntity<GenerationJob> retryGenerationJob(UUID jobId) {
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(GenerationDtoMapper.job(admin.retry(jobId)));
    }

    @Override
    public ResponseEntity<ValidationReport> getValidationReport(UUID reportId) {
        return ResponseEntity.ok(GenerationDtoMapper.report(admin.report(reportId)));
    }

    /** The administrator's id: {@code requestedBy} of an ADMIN job (no learner data, decision 17). */
    static String caller() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication == null || authentication.getName() == null ? "admin" : authentication.getName();
    }
}
