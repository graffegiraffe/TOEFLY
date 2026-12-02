package com.toefly.tutoragent.domain.learner;

import org.jspecify.annotations.Nullable;

/**
 * Running fluency signals of the learner from pronunciation assessments (docs/06 §6.1). Azure fluency is 0–100;
 * pause rate is estimated from word timings when present.
 */
public record FluencySignals(
        @Nullable Double avgAzureFluency, @Nullable Double longPausesPerMinute, int samples) {

    static final double ALPHA = 0.2;

    public FluencySignals {
        if (samples < 0) {
            throw new IllegalArgumentException("samples must be ≥ 0");
        }
    }

    public static FluencySignals empty() {
        return new FluencySignals(null, null, 0);
    }

    public FluencySignals absorb(@Nullable Double fluency, @Nullable Double pausesPerMinute) {
        Double nextFluency = ewma(avgAzureFluency, fluency);
        Double nextPauses = ewma(longPausesPerMinute, pausesPerMinute);
        return new FluencySignals(nextFluency, nextPauses, samples + 1);
    }

    private static @Nullable Double ewma(@Nullable Double previous, @Nullable Double sample) {
        if (sample == null) {
            return previous;
        }
        if (previous == null) {
            return sample;
        }
        return ALPHA * sample + (1 - ALPHA) * previous;
    }
}
