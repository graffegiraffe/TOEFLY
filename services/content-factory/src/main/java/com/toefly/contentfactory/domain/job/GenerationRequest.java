package com.toefly.contentfactory.domain.job;

import com.toefly.contentfactory.domain.task.Cefr;
import com.toefly.contentfactory.domain.task.TaskType;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** The {@code generation-requested} command (docs/08 §8.1). */
public record GenerationRequest(
        UUID requestId,
        GenerationOrigin origin,
        GenerationPriority priority,
        TaskType taskType,
        int count,
        @Nullable Cefr targetCefr,
        @Nullable Double targetDifficulty,
        @Nullable String topicArea,
        List<String> skillFocus,
        String requestedBy,
        @Nullable Instant deadlineAt) {

    public static final int MAX_COUNT = 10;

    public GenerationRequest {
        skillFocus = List.copyOf(skillFocus);
        if (count < 1 || count > MAX_COUNT) {
            throw new IllegalArgumentException("count must be 1–" + MAX_COUNT);
        }
        if (targetDifficulty != null && (targetDifficulty < 0 || targetDifficulty > 1)) {
            throw new IllegalArgumentException("targetDifficulty must be within [0, 1]");
        }
        if (topicArea != null && topicArea.isBlank()) {
            topicArea = null;
        }
    }
}
