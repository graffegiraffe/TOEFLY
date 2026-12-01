package com.toefly.speech.domain.recording;

import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Scores of Azure Pronunciation Assessment, 0–100, with words and IPA phonemes. UNAVAILABLE carries no numbers;
 * {@code quotaExhausted} tells assessment to defer the evaluation instead of scoring without pronunciation.
 */
public record PronunciationResult(
        UUID recordingId,
        PronunciationMode mode,
        PronunciationStatus status,
        boolean quotaExhausted,
        @Nullable String referenceText,
        @Nullable Double accuracy,
        @Nullable Double fluency,
        @Nullable Double completeness,
        @Nullable Double prosody,
        @Nullable Double pronScore,
        @Nullable String recognizedText,
        List<AssessedWord> words) {

    public PronunciationResult {
        words = List.copyOf(words);
    }

    public record AssessedWord(
            String word, double accuracy, String errorType, long offsetMs, long durationMs, List<Phoneme> phonemes) {
        public AssessedWord {
            phonemes = List.copyOf(phonemes);
        }
    }

    public record Phoneme(String ipa, double score) {}

    public static PronunciationResult unavailable(
            UUID recordingId, PronunciationMode mode, @Nullable String referenceText, boolean quotaExhausted) {
        return new PronunciationResult(
                recordingId,
                mode,
                PronunciationStatus.UNAVAILABLE,
                quotaExhausted,
                referenceText,
                null,
                null,
                null,
                null,
                null,
                null,
                List.of());
    }

    /** Worth reusing on a repeated command: a quota miss is retried, a real score is not paid for twice. */
    public boolean reusable() {
        return status == PronunciationStatus.ASSESSED;
    }
}
