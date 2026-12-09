package com.toefly.contentfactory.application.port.in;

import com.toefly.contentfactory.domain.job.GenerationJob;
import com.toefly.contentfactory.domain.job.GenerationJobStatus;
import com.toefly.contentfactory.domain.report.ValidationReport;
import com.toefly.contentfactory.domain.task.TaskType;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Admin screens of docs/05 §6.3. */
public interface GenerationAdminUseCase {

    record Page(List<GenerationJob> items, @Nullable String nextCursor) {

        public Page {
            items = List.copyOf(items);
        }
    }

    Page jobs(@Nullable GenerationJobStatus status, @Nullable TaskType taskType, @Nullable String cursor, int limit);

    GenerationJob job(UUID jobId);

    GenerationJob retry(UUID jobId);

    ValidationReport report(UUID reportId);
}
