package com.toefly.assessment.domain.speaking;

import com.toefly.assessment.domain.speaking.SpeakingThresholds.Delivery;
import com.toefly.assessment.domain.speaking.SpeechPartialResult.TranscriptPart;
import com.toefly.assessment.domain.speaking.SpeechPartialResult.WordTiming;
import java.util.List;

/** Deterministic Delivery 0–5 from pronunciation metrics and pause counts (docs/06 §5.5.3). */
public final class InterviewDelivery {

    private InterviewDelivery() {}

    public record Metrics(double speechSec, int longPauses, int wordCount, double wordsPerMinute) {}

    public static Metrics metrics(TranscriptPart transcript) {
        List<WordTiming> words = transcript.words();
        if (words.isEmpty()) {
            double sec = transcript.durationMs() / 1000.0;
            return new Metrics(sec, 0, 0, 0);
        }
        int start = words.getFirst().startMs();
        int end = words.getLast().endMs();
        double speechSec = Math.max(0, (end - start) / 1000.0);
        int pauses = 0;
        for (int i = 1; i < words.size(); i++) {
            int gap = words.get(i).startMs() - words.get(i - 1).endMs();
            if (gap > 1000) {
                pauses++;
            }
        }
        double wpm = speechSec <= 0 ? 0 : words.size() / (speechSec / 60.0);
        return new Metrics(speechSec, pauses, words.size(), wpm);
    }

    public static int score(
            @org.jspecify.annotations.Nullable Double accuracy,
            @org.jspecify.annotations.Nullable Double fluency,
            @org.jspecify.annotations.Nullable Double prosody,
            Metrics metrics,
            Delivery thresholds,
            boolean useProsody) {
        double a = accuracy == null ? 0 : accuracy;
        double f = fluency == null ? 0 : fluency;
        double p = useProsody && prosody != null ? prosody : f;
        double raw = thresholds.weightAccuracy() * a + thresholds.weightFluency() * f + thresholds.weightProsody() * p;
        int level = 0;
        for (var band : thresholds.bands()) {
            if (raw >= band.min()) {
                level = band.level();
                break;
            }
        }
        if (metrics.speechSec() < thresholds.shortSpeechSec() || metrics.longPauses() > thresholds.maxLongPauses()) {
            level = Math.max(0, level - 1);
        }
        return level;
    }
}
