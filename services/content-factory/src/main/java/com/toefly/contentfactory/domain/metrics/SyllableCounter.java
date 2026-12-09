package com.toefly.contentfactory.domain.metrics;

import java.util.Locale;
import java.util.Map;

/**
 * Syllables of an English word by vowel groups with the usual corrections: a silent final {@code e}, {@code -le}
 * after a consonant, a silent {@code -ed} and {@code -es}, and a small table of exceptions (docs/08 §9.2).
 */
public final class SyllableCounter {

    private static final Map<String, Integer> EXCEPTIONS = Map.ofEntries(
            Map.entry("the", 1),
            Map.entry("people", 2),
            Map.entry("every", 2),
            Map.entry("area", 3),
            Map.entry("idea", 3),
            Map.entry("being", 2),
            Map.entry("science", 2),
            Map.entry("quiet", 2),
            Map.entry("create", 2),
            Map.entry("created", 3),
            Map.entry("real", 1),
            Map.entry("really", 2),
            Map.entry("business", 2),
            Map.entry("different", 3),
            Map.entry("interesting", 4),
            Map.entry("evening", 2),
            Map.entry("family", 3),
            Map.entry("several", 3),
            Map.entry("library", 3),
            Map.entry("museum", 3),
            Map.entry("variety", 4),
            Map.entry("society", 4),
            Map.entry("poem", 2),
            Map.entry("lion", 2),
            Map.entry("science's", 2),
            Map.entry("whole", 1),
            Map.entry("one", 1),
            Map.entry("once", 1),
            Map.entry("someone", 2),
            Map.entry("everyone", 3),
            Map.entry("anyone", 3),
            Map.entry("simile", 3),
            Map.entry("recipe", 3),
            Map.entry("cafe", 2),
            Map.entry("naive", 2),
            Map.entry("being's", 2));

    private SyllableCounter() {}

    public static int count(String word) {
        String w = word.toLowerCase(Locale.ROOT).replaceAll("[^a-z']", "").replace("'", "");
        if (w.isEmpty()) {
            return 0;
        }
        Integer known = EXCEPTIONS.get(w);
        if (known != null) {
            return known;
        }
        if (w.length() <= 3) {
            return 1;
        }
        int groups = 0;
        boolean previousVowel = false;
        for (int i = 0; i < w.length(); i++) {
            boolean vowel = isVowel(w, i);
            if (vowel && !previousVowel) {
                groups++;
            }
            previousVowel = vowel;
        }
        if (w.endsWith("e") && !w.endsWith("le") && !w.endsWith("ee") && !w.endsWith("ye") && groups > 1) {
            groups--;
        } else if (w.endsWith("le") && w.length() > 2 && !isVowel(w, w.length() - 3) && groups == 1) {
            groups = 2;
        }
        if (w.endsWith("ed") && groups > 1 && !w.endsWith("ted") && !w.endsWith("ded")) {
            groups--;
        }
        if (w.endsWith("es") && groups > 1 && !endsWithSibilant(w.substring(0, w.length() - 2))) {
            groups--;
        }
        return Math.max(1, groups);
    }

    private static boolean isVowel(String w, int i) {
        char c = w.charAt(i);
        if ("aeiou".indexOf(c) >= 0) {
            return true;
        }
        // y is a vowel inside or at the end of a word, not at its start (yes, young).
        return c == 'y' && i > 0;
    }

    private static boolean endsWithSibilant(String stem) {
        return stem.endsWith("s")
                || stem.endsWith("x")
                || stem.endsWith("z")
                || stem.endsWith("ch")
                || stem.endsWith("sh")
                || stem.endsWith("c")
                || stem.endsWith("g");
    }
}
