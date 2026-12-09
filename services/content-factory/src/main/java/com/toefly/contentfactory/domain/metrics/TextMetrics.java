package com.toefly.contentfactory.domain.metrics;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Text metrics of docs/08-content-pipeline.md §9.2 used by the profiles and the difficulty estimate: words,
 * sentences, Flesch-Kincaid grade, long words ({@code ≥ 7} letters, the stand-in for {@code offListShare} until the
 * NGSL lists are added) and the mean word length.
 */
public record TextMetrics(
        int words, int sentences, int syllables, double fkgl, double longWordShare, double meanWordLength) {

    public static final Pattern WORD_PATTERN = Pattern.compile("[A-Za-z]+(?:['’-][A-Za-z]+)*");
    private static final Pattern SENTENCE_END = Pattern.compile("[.!?]+[\"”’)]*(?=\\s|$)");
    private static final Set<String> ABBREVIATIONS =
            Set.of("mr", "mrs", "ms", "dr", "prof", "st", "e.g", "i.e", "etc", "vs", "u.s", "a.m", "p.m", "no");

    public static TextMetrics of(String text) {
        List<String> words = words(text);
        int sentences = sentences(text).size();
        int syllables = 0;
        int letters = 0;
        int longWords = 0;
        for (String word : words) {
            syllables += SyllableCounter.count(word);
            int length = word.replaceAll("[^A-Za-z]", "").length();
            letters += length;
            if (length >= 7) {
                longWords++;
            }
        }
        if (words.isEmpty()) {
            return new TextMetrics(0, 0, 0, 0, 0, 0);
        }
        int s = Math.max(1, sentences);
        double fkgl = 0.39 * words.size() / s + 11.8 * syllables / (double) words.size() - 15.59;
        return new TextMetrics(
                words.size(),
                s,
                syllables,
                round(fkgl),
                round((double) longWords / words.size()),
                round((double) letters / words.size()));
    }

    public double meanSentenceLength() {
        return sentences == 0 ? 0 : round((double) words / sentences);
    }

    public static List<String> words(String text) {
        List<String> words = new ArrayList<>();
        Matcher matcher = WORD_PATTERN.matcher(text);
        while (matcher.find()) {
            words.add(matcher.group());
        }
        return words;
    }

    /** Sentences split at {@code . ! ?} except after common abbreviations; empty fragments are dropped. */
    public static List<String> sentences(String text) {
        List<String> out = new ArrayList<>();
        Matcher matcher = SENTENCE_END.matcher(text);
        int start = 0;
        while (matcher.find()) {
            String before = text.substring(start, matcher.start());
            String last = lastToken(before);
            if (matcher.group().startsWith(".") && ABBREVIATIONS.contains(last)) {
                continue;
            }
            add(out, text.substring(start, matcher.end()));
            start = matcher.end();
        }
        add(out, text.substring(start));
        return out;
    }

    private static String lastToken(String text) {
        String[] parts = text.strip().split("\\s+");
        return parts.length == 0 ? "" : parts[parts.length - 1].toLowerCase(java.util.Locale.ROOT);
    }

    private static void add(List<String> out, String sentence) {
        String s = sentence.strip();
        if (!s.isEmpty() && WORD_PATTERN.matcher(s).find()) {
            out.add(s);
        }
    }

    static double round(double value) {
        return Math.round(value * 100) / 100.0;
    }
}
