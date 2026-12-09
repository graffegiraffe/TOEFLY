package com.toefly.contentfactory.domain.policy;

import com.toefly.contentfactory.domain.similarity.Similarity;
import com.toefly.contentfactory.domain.solver.SolverVerdict;
import java.util.ArrayList;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Auto-approval of docs/08-content-pipeline.md §8.8: a set is {@code APPROVED} only when every rule holds, otherwise
 * {@code IN_REVIEW}. The reasons are kept in the report so a reviewer sees why a set waits.
 */
public final class StatusPolicy {

    static final double MAX_Z = 2.0;
    static final double MAX_TARGET_GAP = 0.5;

    private StatusPolicy() {}

    /**
     * Inputs of the decision.
     *
     * @param solver {@code null} for open tasks without a solver
     * @param audioChecked the TTS audio passed duration and WER checks (Listening and Speaking)
     */
    public record Inputs(
            long ruleWarnings,
            GuardOutcome guard,
            @Nullable SolverVerdict solver,
            ValidatorVerdict validator,
            boolean fixed,
            Similarity similarity,
            int cefrSteps,
            double maxAbsZ,
            double targetGap,
            boolean spoken,
            boolean audioChecked,
            Trust trust) {}

    public record Decision(RecommendedStatus status, List<String> reasons) {

        public Decision {
            reasons = List.copyOf(reasons);
        }
    }

    public static Decision decide(Inputs in) {
        List<String> reasons = new ArrayList<>();
        if (in.ruleWarnings() > 1) {
            reasons.add("rule-warnings: " + in.ruleWarnings() + " soft violations (at most 1)");
        }
        if (in.guard() != GuardOutcome.SAFE) {
            reasons.add("guard: " + in.guard());
        }
        if (in.solver() == null) {
            reasons.add("solver: open task, the model answers need a human");
        } else if (in.solver() != SolverVerdict.PASS) {
            reasons.add("solver: " + in.solver());
        }
        if (in.validator() != ValidatorVerdict.PASS || in.fixed()) {
            reasons.add(in.fixed() ? "validator: passed after a fix" : "validator: " + in.validator());
        }
        if (!in.similarity().clearlyNew()) {
            reasons.add(
                    in.similarity().maxCosine() == null
                            ? "similarity: no embeddings to compare"
                            : "similarity: close to a bank set");
        }
        if (in.cefrSteps() > 1) {
            reasons.add("difficulty: the text reads " + in.cefrSteps() + " CEFR steps from the target");
        }
        if (in.maxAbsZ() > MAX_Z) {
            reasons.add("profile: a feature is more than 2 sd from real sets");
        }
        if (in.targetGap() > MAX_TARGET_GAP) {
            reasons.add("difficulty: text difficulty is more than 0.5 from the target");
        }
        if (in.spoken() && !in.audioChecked()) {
            reasons.add("audio: not synthesised and checked yet");
        }
        if (in.trust() != Trust.ACCEPTED) {
            reasons.add("trust: new prompt version (CANARY)");
        }
        return new Decision(reasons.isEmpty() ? RecommendedStatus.APPROVED : RecommendedStatus.IN_REVIEW, reasons);
    }
}
