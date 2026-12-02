package com.toefly.assessment.domain.speaking;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * STT and/or pronunciation for one recording of a Speaking version while the assembler waits for the rest
 * (docs/06 §5.5).
 */
public record SpeechPartialResult(
        UUID submissionId,
        int versionNo,
        UUID recordingId,
        int itemOrdinal,
        @Nullable TranscriptPart transcript,
        @Nullable PronunciationPart pronunciation,
        Instant updatedAt) {

    public SpeechPartialResult {
        if (versionNo < 1 || versionNo > 3) {
            throw new IllegalArgumentException("versionNo is 1..3: " + versionNo);
        }
        if (itemOrdinal < 1) {
            throw new IllegalArgumentException("itemOrdinal starts at 1: " + itemOrdinal);
        }
    }

    public boolean ready() {
        return transcript != null && pronunciation != null;
    }

    public SpeechPartialResult withTranscript(TranscriptPart next, Instant at) {
        return new SpeechPartialResult(submissionId, versionNo, recordingId, itemOrdinal, next, pronunciation, at);
    }

    public SpeechPartialResult withPronunciation(PronunciationPart next, Instant at) {
        return new SpeechPartialResult(submissionId, versionNo, recordingId, itemOrdinal, transcript, next, at);
    }

    public record TranscriptPart(
            boolean available,
            String text,
            List<WordTiming> words,
            int durationMs,
            boolean fallback,
            @Nullable Integer retryAfterSeconds) {

        public TranscriptPart {
            text = text == null ? "" : text;
            words = words == null ? List.of() : List.copyOf(words);
        }
    }

    public record WordTiming(
            String word, int startMs, int endMs, @Nullable Double confidence) {}

    public record PronunciationPart(
            boolean quotaExhausted,
            String status,
            @Nullable String referenceText,
            @Nullable String recognizedText,
            @Nullable Double accuracy,
            @Nullable Double fluency,
            @Nullable Double completeness,
            @Nullable Double prosody,
            @Nullable Double pronScore,
            List<AssessedWord> words,
            @Nullable Integer retryAfterSeconds) {

        public PronunciationPart {
            status = status == null || status.isBlank() ? "UNKNOWN" : status;
            words = words == null ? List.of() : List.copyOf(words);
        }

        public boolean assessed() {
            return "ASSESSED".equalsIgnoreCase(status);
        }
    }

    public record AssessedWord(
            String word,
            double accuracy,
            String errorType,
            int offsetMs,
            int durationMs,
            List<AssessedPhoneme> phonemes) {

        public AssessedWord {
            errorType = errorType == null ? "None" : errorType;
            phonemes = phonemes == null ? List.of() : List.copyOf(phonemes);
        }
    }

    public record AssessedPhoneme(String ipa, double score) {}
}
