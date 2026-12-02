package com.toefly.assessment.domain.speaking;

import java.time.Duration;
import java.util.List;

/** Tunable cut-offs from {@code speaking-thresholds.yaml} (docs/06 §5.5.2–5.5.3). */
public record SpeakingThresholds(
        int version, ListenAndRepeat listenAndRepeat, Interview interview, Duration assemblerTimeout) {

    public record ListenAndRepeat(
            double minSpeechSec,
            int minMatchedWords,
            Score5 score5,
            Score4 score4,
            Score3 score3,
            Score2 score2,
            double lowAccuracyPenaltyBelow,
            double meaningCheckMinWordAccuracy) {}

    public record Score5(double wordAccuracy, int maxInsertions, double minAccuracy, double minFluency) {}

    public record Score4(
            double highWordAccuracy,
            double fullWordAccuracy,
            double midAccuracyMin,
            double midAccuracyMax,
            double minAccuracy) {}

    public record Score3(double wordAccuracy, double highWordAccuracy, double minAccuracy) {}

    public record Score2(double wordAccuracy) {}

    public record Interview(Delivery delivery, Weights weights, int unansweredMax, double minSpeechSecForScore) {}

    public record Delivery(
            double weightAccuracy,
            double weightFluency,
            double weightProsody,
            List<Band> bands,
            double shortSpeechSec,
            int maxLongPauses) {}

    public record Band(double min, int level) {}

    public record Weights(double delivery, double languageUse, double topicDevelopment) {}

    /** Defaults matching docs/06 §5.5 when the YAML is missing keys. */
    public static SpeakingThresholds defaults() {
        return new SpeakingThresholds(
                1,
                new ListenAndRepeat(
                        0.5,
                        2,
                        new Score5(1.0, 1, 80, 70),
                        new Score4(0.9, 1.0, 65, 80, 65),
                        new Score3(0.7, 0.85, 55),
                        new Score2(0.4),
                        45,
                        0.6),
                new Interview(
                        new Delivery(
                                0.4,
                                0.3,
                                0.3,
                                List.of(
                                        new Band(85, 5),
                                        new Band(75, 4),
                                        new Band(62, 3),
                                        new Band(48, 2),
                                        new Band(0.01, 1)),
                                25,
                                6),
                        new Weights(0.34, 0.33, 0.33),
                        1,
                        5),
                Duration.ofMinutes(5));
    }
}
