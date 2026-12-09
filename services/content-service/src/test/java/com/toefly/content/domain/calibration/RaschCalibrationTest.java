package com.toefly.content.domain.calibration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** docs/08 §15.1: a synthetic bank with known b, answers drawn by the Rasch model. */
class RaschCalibrationTest {

    @Test
    @DisplayName("docs/08 §15.1: the estimate recovers b with RMSE < 0.25 at n ≥ 100 (prior b0 off by up to 1)")
    void recoversDifficulty() {
        Random random = new Random(20261209);
        double squared = 0;
        int items = 60;
        for (int k = 0; k < items; k++) {
            double trueB = random.nextGaussian();
            double b0 = trueB + (random.nextDouble() * 2 - 1);
            List<Response> answers = simulate(random, trueB, 200);
            // Several nightly runs, each limited to 0.5.
            double b = b0;
            for (int run = 0; run < 4; run++) {
                b = RaschCalibration.estimate(answers, b0, b).b();
            }
            squared += (b - trueB) * (b - trueB);
        }
        assertThat(Math.sqrt(squared / items)).isLessThan(0.25);
    }

    @Test
    @DisplayName("one run moves b at most 0.5; a change of 0.15 or more is published")
    void stepLimitAndThreshold() {
        List<Response> hard = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            hard.add(new Response(2.0, false));
        }
        RaschCalibration.Estimate estimate = RaschCalibration.estimate(hard, 0.0, 0.0);
        assertThat(estimate.b()).isEqualTo(0.5);
        assertThat(estimate.changed()).isTrue();
        assertThat(estimate.sampleSize()).isEqualTo(40);
        assertThat(estimate.iterations()).isPositive();

        List<Response> asExpected = simulate(new Random(1), 0.0, 400);
        RaschCalibration.Estimate small = RaschCalibration.estimate(asExpected, 0.0, 0.0);
        assertThat(Math.abs(small.b())).isLessThan(0.15);
        assertThat(small.changed()).isFalse();
    }

    @Test
    void eligibility() {
        assertThat(RaschCalibration.eligible(30, 20)).isTrue();
        assertThat(RaschCalibration.eligible(29, 29)).isFalse();
        assertThat(RaschCalibration.eligible(40, 19)).isFalse();
    }

    @Test
    void boundedScale() {
        List<Response> none = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            none.add(new Response(3.9, false));
        }
        assertThat(RaschCalibration.estimate(none, 3.8, 3.8).b()).isEqualTo(4.0);
    }

    static List<Response> simulate(Random random, double b, int n) {
        List<Response> out = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            double theta = random.nextGaussian() * 1.2;
            double p = 1 / (1 + Math.exp(-(theta - b)));
            out.add(new Response(theta, random.nextDouble() < p));
        }
        return out;
    }
}
