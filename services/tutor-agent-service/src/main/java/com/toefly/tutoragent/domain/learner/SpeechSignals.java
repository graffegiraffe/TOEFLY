package com.toefly.tutoragent.domain.learner;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/** Pure updates of phoneme EWMA and fluency from one pronunciation assessment (docs/06 §6.2). */
public final class SpeechSignals {

    public static final double WEAK_ACCURACY = 60.0;
    public static final int WEAK_SAMPLES = 5;

    private SpeechSignals() {}

    public record AssessedPhoneme(String ipa, double accuracy) {}

    public record Update(List<PhonemeSignal> phonemes, FluencySignals fluency, List<String> weakGroups) {

        public Update {
            phonemes = List.copyOf(phonemes);
            weakGroups = List.copyOf(weakGroups);
        }
    }

    public static Update absorb(
            List<PhonemeSignal> previous,
            @Nullable FluencySignals previousFluency,
            List<AssessedPhoneme> samples,
            @Nullable Double azureFluency,
            @Nullable Double longPausesPerMinute) {
        Map<String, PhonemeSignal> byPhoneme = new LinkedHashMap<>();
        for (PhonemeSignal signal : previous) {
            byPhoneme.put(signal.phoneme(), signal);
        }
        List<String> newlyWeak = new ArrayList<>();
        for (AssessedPhoneme sample : samples) {
            if (sample.ipa() == null || sample.ipa().isBlank()) {
                continue;
            }
            String ipa = sample.ipa().strip();
            String group = PhonemeGroups.of(ipa);
            PhonemeSignal before = byPhoneme.get(ipa);
            PhonemeSignal after = before == null
                    ? PhonemeSignal.first(ipa, group, sample.accuracy())
                    : before.absorb(sample.accuracy());
            byPhoneme.put(ipa, after);
            if (after.avgAccuracy() < WEAK_ACCURACY
                    && after.samples() >= WEAK_SAMPLES
                    && (before == null || before.avgAccuracy() >= WEAK_ACCURACY || before.samples() < WEAK_SAMPLES)) {
                if (!newlyWeak.contains(group)) {
                    newlyWeak.add(group);
                }
            }
        }
        FluencySignals fluency = (previousFluency == null ? FluencySignals.empty() : previousFluency)
                .absorb(azureFluency, longPausesPerMinute);
        return new Update(List.copyOf(byPhoneme.values()), fluency, newlyWeak);
    }

    /** Long pauses (> 0.7 s) between words, per minute of speech (docs/06 §5.5 / §6.2). */
    public static @Nullable Double longPausesPerMinute(List<WordTiming> words) {
        if (words.size() < 2) {
            return null;
        }
        int pauses = 0;
        int endMs = 0;
        for (WordTiming word : words) {
            if (endMs > 0 && word.offsetMs() - endMs > 700) {
                pauses++;
            }
            endMs = Math.max(endMs, word.offsetMs() + word.durationMs());
        }
        if (endMs <= 0) {
            return null;
        }
        return pauses * 60_000.0 / endMs;
    }

    public record WordTiming(int offsetMs, int durationMs) {}
}
