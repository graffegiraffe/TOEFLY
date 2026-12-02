package com.toefly.assessment.domain.speaking;

import com.toefly.assessment.domain.speaking.SpeakingThresholds.ListenAndRepeat;
import com.toefly.assessment.domain.speaking.SpeechPartialResult.PronunciationPart;
import com.toefly.assessment.domain.speaking.SpeechPartialResult.TranscriptPart;

/**
 * Deterministic 0–5 score for one Listen and Repeat sentence (docs/06 §5.5.2). Meaning-check is supplied by the
 * caller; when unknown, form/function-only mismatches count as meaning preserved.
 */
public final class ListenAndRepeatScorer {

    private ListenAndRepeatScorer() {}

    public record ItemScore(
            int score,
            double wordAccuracy,
            double accuracy,
            double fluency,
            boolean meaningPreserved,
            boolean degraded,
            String accuracyNote,
            String pronunciationNote) {}

    public static ItemScore score(
            String reference,
            TranscriptPart transcript,
            PronunciationPart pronunciation,
            ListenAndRepeat thresholds,
            Boolean meaningPreservedOverride) {
        String hyp = transcript.available() ? transcript.text() : "";
        String azure = pronunciation.recognizedText() == null ? "" : pronunciation.recognizedText();
        RepeatAlignment alignment = RepeatAlignment.best(reference, hyp, azure);
        double accuracy =
                pronunciation.accuracy() != null ? pronunciation.accuracy() : whisperAccuracyProxy(transcript);
        double fluency = pronunciation.fluency() != null ? pronunciation.fluency() : whisperFluencyProxy(transcript);
        boolean degraded = !pronunciation.assessed();
        double speechSec = transcript.durationMs() / 1000.0;
        if (speechSec < thresholds.minSpeechSec() || alignment.matched() < thresholds.minMatchedWords()) {
            return new ItemScore(
                    0,
                    alignment.wordAccuracy(),
                    accuracy,
                    fluency,
                    false,
                    degraded,
                    "Too little intelligible speech matched the reference.",
                    degraded
                            ? "Pronunciation estimated without phoneme analysis."
                            : "Pronunciation not scored for an empty response.");
        }
        boolean meaningPreserved = meaningPreservedOverride != null
                ? meaningPreservedOverride
                : alignment.onlyFormOrFunctionChanges() || alignment.wordAccuracy() >= 0.9;
        int score = rules(alignment, accuracy, fluency, meaningPreserved, thresholds);
        if (accuracy < thresholds.lowAccuracyPenaltyBelow() && score > 1) {
            score -= 1;
        }
        return new ItemScore(
                score,
                alignment.wordAccuracy(),
                accuracy,
                fluency,
                meaningPreserved,
                degraded,
                "Word accuracy " + pct(alignment.wordAccuracy()) + " vs the reference.",
                "Azure accuracy " + round(accuracy) + ", fluency " + round(fluency)
                        + (degraded ? " (degraded)." : "."));
    }

    private static int rules(
            RepeatAlignment alignment, double accuracy, double fluency, boolean meaningPreserved, ListenAndRepeat t) {
        var s5 = t.score5();
        if (alignment.wordAccuracy() >= s5.wordAccuracy()
                && alignment.insertions() <= s5.maxInsertions()
                && accuracy >= s5.minAccuracy()
                && fluency >= s5.minFluency()) {
            return 5;
        }
        var s4 = t.score4();
        boolean highForm = alignment.wordAccuracy() >= s4.highWordAccuracy() && alignment.onlyFormOrFunctionChanges();
        boolean fullMid = alignment.wordAccuracy() >= s4.fullWordAccuracy()
                && accuracy >= s4.midAccuracyMin()
                && accuracy < s4.midAccuracyMax();
        if ((highForm || fullMid) && meaningPreserved && accuracy >= s4.minAccuracy()) {
            return 4;
        }
        var s3 = t.score3();
        if (alignment.wordAccuracy() >= s3.wordAccuracy()
                && (meaningPreserved || alignment.wordAccuracy() >= s3.highWordAccuracy())
                && accuracy >= s3.minAccuracy()) {
            return 3;
        }
        if (alignment.wordAccuracy() >= t.score2().wordAccuracy()) {
            return 2;
        }
        return 1;
    }

    private static double whisperAccuracyProxy(TranscriptPart transcript) {
        if (transcript.words().isEmpty()) {
            return 0;
        }
        double sum = 0;
        int n = 0;
        for (var w : transcript.words()) {
            if (w.confidence() != null) {
                sum += w.confidence() * 100;
                n++;
            }
        }
        return n == 0 ? 50 : sum / n;
    }

    private static double whisperFluencyProxy(TranscriptPart transcript) {
        if (transcript.words().size() < 2 || transcript.durationMs() <= 0) {
            return 40;
        }
        double speechSec = transcript.durationMs() / 1000.0;
        double wpm = transcript.words().size() / (speechSec / 60.0);
        if (wpm >= 120) {
            return 80;
        }
        if (wpm >= 90) {
            return 70;
        }
        if (wpm >= 60) {
            return 55;
        }
        return 40;
    }

    private static String pct(double ratio) {
        return round(ratio * 100) + "%";
    }

    private static String round(double value) {
        return Integer.toString((int) Math.round(value));
    }
}
