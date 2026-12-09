package com.toefly.mockexam.domain.session;

import com.toefly.mockexam.domain.exam.TaskType;
import java.util.UUID;

/** AI or tutor score 0–5 of a Writing or Speaking submission of the session ({@code submission-evaluated}). */
public record Evaluation(UUID submissionId, UUID itemSetId, TaskType taskType, double score) {}
