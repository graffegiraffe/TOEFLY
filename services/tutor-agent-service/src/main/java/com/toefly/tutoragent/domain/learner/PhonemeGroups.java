package com.toefly.tutoragent.domain.learner;

import java.util.Locale;
import java.util.Map;

/** Maps IPA phonemes to {@code PRONUNCIATION.*} groups (docs/06 §6.3). */
public final class PhonemeGroups {

    private static final Map<String, String> BY_IPA = Map.ofEntries(
            Map.entry("θ", "PRONUNCIATION.TH"),
            Map.entry("ð", "PRONUNCIATION.TH"),
            Map.entry("iː", "PRONUNCIATION.VOWEL_LENGTH"),
            Map.entry("i", "PRONUNCIATION.VOWEL_LENGTH"),
            Map.entry("ɪ", "PRONUNCIATION.VOWEL_LENGTH"),
            Map.entry("uː", "PRONUNCIATION.VOWEL_LENGTH"),
            Map.entry("u", "PRONUNCIATION.VOWEL_LENGTH"),
            Map.entry("ʊ", "PRONUNCIATION.VOWEL_LENGTH"),
            Map.entry("v", "PRONUNCIATION.V_W"),
            Map.entry("w", "PRONUNCIATION.V_W"),
            Map.entry("r", "PRONUNCIATION.R_L"),
            Map.entry("ɹ", "PRONUNCIATION.R_L"),
            Map.entry("l", "PRONUNCIATION.R_L"),
            Map.entry("h", "PRONUNCIATION.H"),
            Map.entry("ŋ", "PRONUNCIATION.NG"),
            Map.entry("ə", "PRONUNCIATION.REDUCTION"),
            Map.entry("ɚ", "PRONUNCIATION.REDUCTION"));

    private PhonemeGroups() {}

    public static String of(String ipa) {
        if (ipa == null || ipa.isBlank()) {
            return "PRONUNCIATION.OTHER";
        }
        String key = ipa.strip().toLowerCase(Locale.ROOT);
        return BY_IPA.getOrDefault(key, "PRONUNCIATION.OTHER");
    }
}
