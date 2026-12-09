package com.toefly.speech.domain.synthesis;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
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

    /** Female and male voices of each accent for generated Listening (docs/12 stage 9, decision 11). */
    private static final Map<String, List<String>> SPEAKERS = Map.of(
            "US", List.of("en-US-JennyNeural", "en-US-GuyNeural"),
            "UK", List.of("en-GB-SoniaNeural", "en-GB-RyanNeural"),
            "AU", List.of("en-AU-NatashaNeural", "en-AU-WilliamNeural"),
            "CA", List.of("en-CA-ClaraNeural", "en-CA-LiamNeural"));

    private static final Set<String> MEN =
            Set.of("en-US-GuyNeural", "en-GB-RyanNeural", "en-AU-WilliamNeural", "en-CA-LiamNeural");

    private static final Pattern AZURE_VOICE = Pattern.compile("en-(US|GB|AU|CA)-[A-Z][a-z]+Neural");

    private Voices() {}

    /** The voice of a speaker by accent and gender; US when the accent is unknown. */
    public static String forSpeaker(@Nullable String accent, boolean woman) {
        String key = accent == null ? "US" : accent.toUpperCase(Locale.ROOT).replace("GB", "UK");
        List<String> pair = SPEAKERS.getOrDefault(key, SPEAKERS.get("US"));
        return woman ? pair.getFirst() : pair.get(1);
    }

    /** Another voice of the same gender, for a second speaker who would otherwise sound the same. */
    public static String another(String voice) {
        boolean woman = !MEN.contains(voice);
        return SPEAKERS.keySet().stream()
                .sorted()
                .map(accent -> forSpeaker(accent, woman))
                .filter(candidate -> !candidate.equals(voice))
                .findFirst()
                .orElse(voice);
    }

    public static boolean woman(String voice) {
        return !MEN.contains(voice);
    }

    /** The {@code voiceId} of a TTS ref when it names an English Azure neural voice, else {@code null}. */
    public static @Nullable String named(@Nullable Object voiceId) {
        return voiceId instanceof String voice && AZURE_VOICE.matcher(voice).matches() ? voice : null;
    }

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
