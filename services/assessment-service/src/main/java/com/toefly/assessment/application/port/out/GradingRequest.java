package com.toefly.assessment.application.port.out;

import com.toefly.assessment.domain.submission.TaskType;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** One pass of a grader as a call of {@code POST /internal/v1/ai/chat/completions}. */
public record GradingRequest(
        TaskType taskType,
        String passTag,
        UUID userId,
        Map<String, Object> variables,
        List<String> allowList,
        String idempotencyKey,
        @Nullable Integer promptVersion) {

    public GradingRequest {
        variables = Map.copyOf(variables);
        allowList = List.copyOf(allowList);
    }

    public String promptKey() {
        if (taskType == TaskType.WRITE_EMAIL) {
            return "writing.grade.email";
        }
        if (taskType == TaskType.WRITE_ACADEMIC_DISCUSSION) {
            return "writing.grade.discussion";
        }
        if (taskType == TaskType.TAKE_AN_INTERVIEW) {
            return "speaking.interview.content";
        }
        throw new IllegalArgumentException("no chat prompt for " + taskType);
    }

    public String useCase() {
        return taskType.speaking() ? "SPEAKING_CONTENT_GRADING" : "WRITING_GRADING";
    }

    public String feature() {
        return taskType.speaking() ? "speaking-review" : "writing-review";
    }
}
