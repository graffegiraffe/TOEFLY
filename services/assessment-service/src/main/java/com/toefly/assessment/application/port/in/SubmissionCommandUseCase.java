package com.toefly.assessment.application.port.in;

import com.toefly.assessment.domain.evaluation.Evaluation;
import com.toefly.assessment.domain.submission.Submission;
import com.toefly.assessment.domain.submission.SubmissionResponse;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Commands of the Writing and Speaking loops (docs/05-api-contracts.md §6.5). */
public interface SubmissionCommandUseCase {

    Submission create(Caller caller, CreateSubmissionCommand command);

    /** Autosave; {@code expectedVersion} from If-Match, or null to take the latest. */
    Submission saveDraft(
            Caller caller, UUID submissionId, String text, int elapsedSeconds, @Nullable Integer expectedVersion);

    /** Bind a speech recording to an item of the current Speaking draft. */
    SubmissionResponse attachRecording(
            Caller caller, UUID submissionId, UUID itemId, UUID recordingId, @Nullable Integer expectedVersion);

    Submission submit(Caller caller, UUID submissionId);

    Submission startRevision(Caller caller, UUID submissionId);

    Evaluation tutorEvaluation(
            Caller caller, UUID submissionId, TutorEvaluationCommand command, @Nullable Integer expectedVersion);
}
