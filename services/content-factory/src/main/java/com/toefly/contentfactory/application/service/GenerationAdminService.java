package com.toefly.contentfactory.application.service;

import com.toefly.contentfactory.application.port.in.GenerationAdminUseCase;
import com.toefly.contentfactory.application.port.in.NotFoundException;
import com.toefly.contentfactory.application.port.out.GenerationJobRepository;
import com.toefly.contentfactory.application.port.out.ValidationReportRepository;
import com.toefly.contentfactory.domain.job.GenerationJob;
import com.toefly.contentfactory.domain.job.GenerationJobStatus;
import com.toefly.contentfactory.domain.report.ValidationReport;
import com.toefly.contentfactory.domain.task.TaskType;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Jobs, retries and reports for the admin screen (docs/05 §6.3). */
@Service
public class GenerationAdminService implements GenerationAdminUseCase {

    private final GenerationJobRepository jobs;
    private final ValidationReportRepository reports;
    private final Clock clock;

    public GenerationAdminService(GenerationJobRepository jobs, ValidationReportRepository reports, Clock clock) {
        this.jobs = jobs;
        this.reports = reports;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public Page jobs(
            @Nullable GenerationJobStatus status, @Nullable TaskType taskType, @Nullable String cursor, int limit) {
        UUID after = cursor(cursor);
        int size = Math.max(1, Math.min(50, limit));
        List<GenerationJob> rows = jobs.page(status, taskType, after, size + 1);
        boolean more = rows.size() > size;
        List<GenerationJob> page = more ? rows.subList(0, size) : rows;
        return new Page(page, more ? page.getLast().id().toString() : null);
    }

    @Override
    @Transactional(readOnly = true)
    public GenerationJob job(UUID jobId) {
        return jobs.findById(jobId).orElseThrow(() -> new NotFoundException("No generation job " + jobId));
    }

    @Override
    @Transactional
    public GenerationJob retry(UUID jobId) {
        GenerationJob retried = job(jobId).retried(clock.instant());
        jobs.save(retried);
        return retried;
    }

    @Override
    @Transactional(readOnly = true)
    public ValidationReport report(UUID reportId) {
        return reports.findById(reportId).orElseThrow(() -> new NotFoundException("No validation report " + reportId));
    }

    static @Nullable UUID cursor(@Nullable String cursor) {
        if (cursor == null || cursor.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(cursor);
        } catch (IllegalArgumentException broken) {
            throw new IllegalArgumentException("cursor is not valid");
        }
    }
}
