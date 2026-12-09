package com.toefly.contentfactory.application.port.out;

import com.toefly.contentfactory.domain.job.GenerationJob;
import com.toefly.contentfactory.domain.job.GenerationJobStatus;
import com.toefly.contentfactory.domain.task.TaskType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

public interface GenerationJobRepository {

    Optional<GenerationJob> findById(UUID id);

    Optional<GenerationJob> findByRequestId(UUID requestId);

    /** Inserts a job; {@code false} when a job of the same {@code requestId} exists (INV-FAC-02). */
    boolean insert(GenerationJob job);

    void save(GenerationJob job);

    /** The open job to work on next: due, {@code URGENT} first, then the oldest. */
    Optional<GenerationJob> nextDue(Instant now);

    /** Newest first; the cursor is the id of the last row of the previous page. */
    List<GenerationJob> page(
            @Nullable GenerationJobStatus status, @Nullable TaskType taskType, @Nullable UUID after, int limit);

    /** Topics of the latest slots of the type, newest first (the {@code avoidTopics} of the prompt). */
    List<String> recentTopics(TaskType type, int limit);
}
