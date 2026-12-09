package com.toefly.contentfactory.domain.similarity;

import com.toefly.contentfactory.domain.metrics.TextMetrics;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Word overlap of two texts as docs/08 §8.7 measures it: the share of word 6-grams of the candidate found in the
 * other text and the longest common run of words. Used for duplicates inside one job (content-service measures the
 * bank).
 */
public record Overlap(double ngramShare, int longestRun) {

    static final int N = 6;

    public static Overlap of(String candidate, String other) {
        List<String> a = words(candidate);
        List<String> b = words(other);
        Set<String> grams = grams(b);
        List<String> mine = List.copyOf(gramsList(a));
        long found = mine.stream().filter(grams::contains).count();
        double share = mine.isEmpty() ? 0 : Math.round(1000.0 * found / mine.size()) / 1000.0;
        return new Overlap(share, longestRun(a, b));
    }

    static List<String> words(String text) {
        return TextMetrics.words(text.toLowerCase(Locale.ROOT).replace('’', '\''));
    }

    static Set<String> grams(List<String> words) {
        return new HashSet<>(gramsList(words));
    }

    static List<String> gramsList(List<String> words) {
        java.util.ArrayList<String> out = new java.util.ArrayList<>();
        for (int i = 0; i + N <= words.size(); i++) {
            out.add(String.join(" ", words.subList(i, i + N)));
        }
        return out;
    }

    /** Longest common substring over words, O(n·m). */
    static int longestRun(List<String> a, List<String> b) {
        int best = 0;
        int[] previous = new int[b.size() + 1];
        for (String word : a) {
            int[] current = new int[b.size() + 1];
            for (int j = 1; j <= b.size(); j++) {
                if (word.equals(b.get(j - 1))) {
                    current[j] = previous[j - 1] + 1;
                    best = Math.max(best, current[j]);
                }
            }
            previous = current;
        }
        return best;
    }
}
