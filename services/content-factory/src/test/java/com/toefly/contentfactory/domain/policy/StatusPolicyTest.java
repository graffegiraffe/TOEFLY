package com.toefly.contentfactory.domain.policy;

import static org.assertj.core.api.Assertions.assertThat;

import com.toefly.contentfactory.domain.similarity.Similarity;
import com.toefly.contentfactory.domain.solver.SolverVerdict;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** docs/08 §8.8: auto-approval needs every rule; one failed rule means IN_REVIEW with its reason. */
class StatusPolicyTest {

    static StatusPolicy.Inputs approvable() {
        return new StatusPolicy.Inputs(
                1,
                GuardOutcome.SAFE,
                SolverVerdict.PASS,
                ValidatorVerdict.PASS,
                false,
                new Similarity(0.5, 0.0, 4),
                0,
                1.5,
                0.2,
                false,
                false,
                Trust.ACCEPTED);
    }

    @Test
    void everyRuleHolds() {
        StatusPolicy.Decision decision = StatusPolicy.decide(approvable());

        assertThat(decision.status()).isEqualTo(RecommendedStatus.APPROVED);
        assertThat(decision.reasons()).isEmpty();
    }

    @Test
    @DisplayName("each broken rule alone sends the set to review")
    void eachRule() {
        var base = approvable();
        assertReason(
                new StatusPolicy.Inputs(
                        2,
                        base.guard(),
                        base.solver(),
                        base.validator(),
                        false,
                        base.similarity(),
                        0,
                        1.5,
                        0.2,
                        false,
                        false,
                        Trust.ACCEPTED),
                "rule-warnings");
        assertReason(
                new StatusPolicy.Inputs(
                        1,
                        GuardOutcome.UNAVAILABLE,
                        base.solver(),
                        base.validator(),
                        false,
                        base.similarity(),
                        0,
                        1.5,
                        0.2,
                        false,
                        false,
                        Trust.ACCEPTED),
                "guard");
        assertReason(
                new StatusPolicy.Inputs(
                        1,
                        base.guard(),
                        SolverVerdict.AMBIGUOUS,
                        base.validator(),
                        false,
                        base.similarity(),
                        0,
                        1.5,
                        0.2,
                        false,
                        false,
                        Trust.ACCEPTED),
                "solver: AMBIGUOUS");
        assertReason(
                new StatusPolicy.Inputs(
                        1,
                        base.guard(),
                        null,
                        base.validator(),
                        false,
                        base.similarity(),
                        0,
                        1.5,
                        0.2,
                        false,
                        false,
                        Trust.ACCEPTED),
                "open task");
        assertReason(
                new StatusPolicy.Inputs(
                        1,
                        base.guard(),
                        base.solver(),
                        ValidatorVerdict.PASS,
                        true,
                        base.similarity(),
                        0,
                        1.5,
                        0.2,
                        false,
                        false,
                        Trust.ACCEPTED),
                "after a fix");
        assertReason(
                new StatusPolicy.Inputs(
                        1,
                        base.guard(),
                        base.solver(),
                        ValidatorVerdict.FIX,
                        false,
                        base.similarity(),
                        0,
                        1.5,
                        0.2,
                        false,
                        false,
                        Trust.ACCEPTED),
                "validator: FIX");
        assertReason(
                new StatusPolicy.Inputs(
                        1,
                        base.guard(),
                        base.solver(),
                        base.validator(),
                        false,
                        new Similarity(0.88, 0.0, 4),
                        0,
                        1.5,
                        0.2,
                        false,
                        false,
                        Trust.ACCEPTED),
                "close to a bank set");
        assertReason(
                new StatusPolicy.Inputs(
                        1,
                        base.guard(),
                        base.solver(),
                        base.validator(),
                        false,
                        new Similarity(null, 0.0, 4),
                        0,
                        1.5,
                        0.2,
                        false,
                        false,
                        Trust.ACCEPTED),
                "no embeddings");
        assertReason(
                new StatusPolicy.Inputs(
                        1,
                        base.guard(),
                        base.solver(),
                        base.validator(),
                        false,
                        base.similarity(),
                        2,
                        1.5,
                        0.2,
                        false,
                        false,
                        Trust.ACCEPTED),
                "CEFR steps");
        assertReason(
                new StatusPolicy.Inputs(
                        1,
                        base.guard(),
                        base.solver(),
                        base.validator(),
                        false,
                        base.similarity(),
                        0,
                        2.4,
                        0.2,
                        false,
                        false,
                        Trust.ACCEPTED),
                "2 sd");
        assertReason(
                new StatusPolicy.Inputs(
                        1,
                        base.guard(),
                        base.solver(),
                        base.validator(),
                        false,
                        base.similarity(),
                        0,
                        1.5,
                        0.7,
                        false,
                        false,
                        Trust.ACCEPTED),
                "0.5 from the target");
        assertReason(
                new StatusPolicy.Inputs(
                        1,
                        base.guard(),
                        base.solver(),
                        base.validator(),
                        false,
                        base.similarity(),
                        0,
                        1.5,
                        0.2,
                        true,
                        false,
                        Trust.ACCEPTED),
                "audio");
        assertReason(
                new StatusPolicy.Inputs(
                        1,
                        base.guard(),
                        base.solver(),
                        base.validator(),
                        false,
                        base.similarity(),
                        0,
                        1.5,
                        0.2,
                        false,
                        false,
                        Trust.CANARY),
                "CANARY");
    }

    @Test
    void duplicatesAreRejectedNotReviewed() {
        assertThat(new Similarity(0.95, 0, 0).duplicate()).isTrue();
        assertThat(new Similarity(0.5, 0.04, 0).duplicate()).isTrue();
        assertThat(new Similarity(null, 0, 12).duplicate()).isTrue();
        assertThat(new Similarity(null, 0, 11).duplicate()).isFalse();
    }

    static void assertReason(StatusPolicy.Inputs inputs, String reason) {
        StatusPolicy.Decision decision = StatusPolicy.decide(inputs);
        assertThat(decision.status()).isEqualTo(RecommendedStatus.IN_REVIEW);
        assertThat(decision.reasons()).singleElement().asString().contains(reason);
    }
}
