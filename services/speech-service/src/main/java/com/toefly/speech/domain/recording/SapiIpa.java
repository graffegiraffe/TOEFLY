package com.toefly.speech.domain.recording;

import java.util.Locale;
import java.util.Map;

/**
 * The American English phone set of SAPI, which Azure Pronunciation Assessment returns by default, in IPA (docs/05
 * §8.5.8). A symbol outside the table is kept as is.
 */
public final class SapiIpa {

    private static final Map<String, String> IPA = Map.ofEntries(
            Map.entry("aa", "ɑ"),
            Map.entry("ae", "æ"),
            Map.entry("ah", "ʌ"),
            Map.entry("ao", "ɔ"),
            Map.entry("aw", "aʊ"),
            Map.entry("ax", "ə"),
            Map.entry("ay", "aɪ"),
            Map.entry("b", "b"),
            Map.entry("ch", "tʃ"),
            Map.entry("d", "d"),
            Map.entry("dh", "ð"),
            Map.entry("eh", "ɛ"),
            Map.entry("er", "ɝ"),
            Map.entry("ey", "eɪ"),
            Map.entry("f", "f"),
            Map.entry("g", "ɡ"),
            Map.entry("h", "h"),
            Map.entry("ih", "ɪ"),
            Map.entry("iy", "i"),
            Map.entry("jh", "dʒ"),
            Map.entry("k", "k"),
            Map.entry("l", "l"),
            Map.entry("m", "m"),
            Map.entry("n", "n"),
            Map.entry("ng", "ŋ"),
            Map.entry("ow", "oʊ"),
            Map.entry("oy", "ɔɪ"),
            Map.entry("p", "p"),
            Map.entry("r", "ɹ"),
            Map.entry("s", "s"),
            Map.entry("sh", "ʃ"),
            Map.entry("t", "t"),
            Map.entry("th", "θ"),
            Map.entry("uh", "ʊ"),
            Map.entry("uw", "u"),
            Map.entry("v", "v"),
            Map.entry("w", "w"),
            Map.entry("y", "j"),
            Map.entry("z", "z"),
            Map.entry("zh", "ʒ"));

    private SapiIpa() {}

    public static String ipa(String sapi) {
        return IPA.getOrDefault(sapi.strip().toLowerCase(Locale.ROOT), sapi.strip());
    }
}
