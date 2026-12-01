package com.toefly.speech.domain.recording;

import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * The text of a recording with word timings in milliseconds. {@code fallback} — the text came from the recognizer of
 * Azure because Whisper was down; {@code available = false} — neither gave text (docs/06 §5.5.4).
 */
public record Transcript(
        UUID recordingId,
        boolean available,
        String text,
        List<Word> words,
        long durationMs,
        String language,
        @Nullable String provider,
        @Nullable String model,
        boolean fallback) {

    public Transcript {
        words = List.copyOf(words);
    }

    public record Word(
            String w, long startMs, long endMs, @Nullable Double p) {}

    public static Transcript unavailable(UUID recordingId, long durationMs, String language) {
        return new Transcript(recordingId, false, "", List.of(), durationMs, language, null, null, false);
    }

    /** An answer that can not be scored (foreign, missing or deleted recording): it counts as silence. */
    public static Transcript silent(UUID recordingId, long durationMs, String language) {
        return new Transcript(recordingId, true, "", List.of(), durationMs, language, null, null, false);
    }

    /** Text and word timings from the recognizer of the pronunciation assessment. */
    public static Transcript fromPronunciation(PronunciationResult result, long durationMs, String language) {
        List<Word> words = result.words().stream()
                .filter(word -> !"Omission".equals(word.errorType()))
                .map(word -> new Word(word.word(), word.offsetMs(), word.offsetMs() + word.durationMs(), null))
                .toList();
        String text = result.recognizedText() == null ? "" : result.recognizedText();
        return new Transcript(
                result.recordingId(), true, text, words, durationMs, language, "AZURE_SPEECH", null, true);
    }
}
