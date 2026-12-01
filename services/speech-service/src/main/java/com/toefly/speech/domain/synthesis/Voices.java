package com.toefly.speech.domain.synthesis;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Azure neural voices of TOEFLY. The interviewer of an item set is picked by {@code hash(itemSetId)} from the pool of
 * docs/06 §5.9; the model answer gets the next voice of the pool so the two never sound the same.
 */
public final class Voices {

    public static final List<String> POOL = List.of(
            "en-US-JennyNeural", "en-US-GuyNeural", "en-GB-SoniaNeural", "en-AU-NatashaNeural", "en-CA-ClaraNeural");

    private static final Map<String, String> BY_ACCENT = Map.of(
            "US", "en-US-JennyNeural",
            "UK", "en-GB-SoniaNeural",
            "GB", "en-GB-SoniaNeural",
            "AU", "en-AU-NatashaNeural",
            "CA", "en-CA-ClaraNeural");

    private static final Map<String, String> BY_LOCALE = Map.of(
            "en-us", "en-US-JennyNeural",
            "en-gb", "en-GB-SoniaNeural",
            "en-au", "en-AU-NatashaNeural",
            "en-ca", "en-CA-ClaraNeural");

    private Voices() {}

    public static String interviewer(UUID itemSetId) {
        return POOL.get(slot(itemSetId));
    }

    public static String modelAnswer(UUID itemSetId) {
        return POOL.get((slot(itemSetId) + 1) % POOL.size());
    }

    /** The voice of a Listen and Repeat sentence by its {@code audio.accent}; US when the accent is unknown. */
    public static String forAccent(@Nullable String accent) {
        return accent == null
                ? POOL.getFirst()
                : BY_ACCENT.getOrDefault(accent.toUpperCase(Locale.ROOT), POOL.getFirst());
    }

    /** A voice of the pool or a locale such as {@code en-GB}; anything else is refused. */
    public static String resolve(String voiceOrLocale) {
        String locale = BY_LOCALE.get(voiceOrLocale.toLowerCase(Locale.ROOT));
        if (locale != null) {
            return locale;
        }
        if (POOL.contains(voiceOrLocale)) {
            return voiceOrLocale;
        }
        throw new IllegalArgumentException("unknown voice " + voiceOrLocale + "; use one of " + POOL);
    }

    private static int slot(UUID itemSetId) {
        return Math.floorMod(itemSetId.toString().hashCode(), POOL.size());
    }
}
