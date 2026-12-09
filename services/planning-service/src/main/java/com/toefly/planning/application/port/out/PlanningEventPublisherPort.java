package com.toefly.planning.application.port.out;

import com.toefly.planning.domain.plan.StudyPlan;
import com.toefly.planning.domain.week.Rebalance;
import com.toefly.planning.domain.week.Week;
import com.toefly.planning.domain.week.WeekTask;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** Domain events of planning-service, written to the outbox in the transaction of the change. */
public interface PlanningEventPublisherPort {

    List<String> topics();

    void studyPlanCreated(StudyPlan plan, Cause cause);

    /** {@code week-draft-generated} and {@code week-published} of a week without a tutor (AC-04.07.1). */
    void weekPublished(Week week, Cause cause);

    /** {@code week-draft-generated} of a draft that waits for the tutor until its deadline (AC-04.08.1). */
    void weekAwaitingApproval(Week week, Cause cause);

    /** {@code week-published} of a draft the tutor approved or that went out without the tutor (AC-04.08.2/3). */
    void weekApproved(Week week, Cause cause);

    void weekTaskCompleted(Week week, WeekTask task, LocalDate localDate, Cause cause);

    void weekRebalanced(Week week, Rebalance rebalance, Instant occurredAt, Cause cause);

    void weekCompleted(Week week, Cause cause);

    /**
     * {@code content-factory.generation-requested}: the week lacked fresh sets of a type (docs/12 stage 9, decision
     * 12).
     *
     * @param targetDifficulty {@code (b/3 + 1)/2} of the learner's target {@code b}, in [0, 1]
     */
    record GenerationCommand(
            java.util.UUID requestId,
            java.util.UUID weekId,
            com.toefly.planning.domain.week.TaskType taskType,
            int count,
            String targetCefr,
            double targetDifficulty,
            Instant deadlineAt) {}

    void generationRequested(GenerationCommand command, Cause cause);
}
