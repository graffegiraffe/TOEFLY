package com.toefly.assessment.domain.speaking;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Normalises Spoken English for Listen and Repeat alignment without ICU/Stanford (docs/12 phase 6 decision 6):
 * lower-case, strip punctuation, expand contractions, spell small numbers, light suffix lemmatisation.
 */
public final class TextNormalizer {

    private static final Pattern NON_WORD = Pattern.compile("[^a-z0-9'\\s]+");
    private static final Pattern SPACES = Pattern.compile("\\s+");

    private static final Map<String, String> CONTRACTIONS = contractions();
    private static final Map<String, String> NUMBERS = numbers();
    private static final Map<String, String> IRREGULAR = irregular();
    private static final Set<String> FUNCTION_WORDS = Set.of(
            "a", "an", "the", "and", "or", "but", "to", "of", "in", "on", "at", "for", "from", "with", "by", "as", "is",
            "are", "was", "were", "be", "been", "being", "am", "do", "does", "did", "have", "has", "had", "i", "you",
            "he", "she", "it", "we", "they", "me", "him", "her", "us", "them", "my", "your", "his", "its", "our",
            "their", "this", "that", "these", "those", "not", "no", "so", "if", "than", "then", "too", "very", "just",
            "about", "into", "over", "after", "before", "up", "down", "out", "off", "can", "could", "will", "would",
            "shall", "should", "may", "might", "must");

    private TextNormalizer() {}

    public static List<String> tokens(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        String lower = text.toLowerCase(Locale.ROOT);
        String expanded = expandContractions(lower);
        String cleaned = NON_WORD.matcher(expanded).replaceAll(" ");
        String[] raw = SPACES.split(cleaned.trim());
        List<String> tokens = new ArrayList<>();
        for (String piece : raw) {
            if (piece.isBlank()) {
                continue;
            }
            String number = NUMBERS.get(piece);
            String base = number != null ? number : piece;
            tokens.add(lemma(base));
        }
        return tokens;
    }

    public static boolean functionWord(String lemma) {
        return FUNCTION_WORDS.contains(lemma);
    }

    /** Same lemma after light stemming: form-only change for scoring. */
    public static boolean sameLemma(String a, String b) {
        return lemma(a).equals(lemma(b));
    }

    static String lemma(String word) {
        String irregular = IRREGULAR.get(word);
        if (irregular != null) {
            return irregular;
        }
        if (word.length() > 4 && word.endsWith("ies")) {
            return word.substring(0, word.length() - 3) + "y";
        }
        if (word.length() > 3 && word.endsWith("es") && !word.endsWith("ss")) {
            return word.substring(0, word.length() - 2);
        }
        if (word.length() > 3 && word.endsWith("ed")) {
            return word.substring(0, word.length() - 2);
        }
        if (word.length() > 3 && word.endsWith("ing")) {
            return word.substring(0, word.length() - 3);
        }
        if (word.length() > 3 && word.endsWith("s") && !word.endsWith("ss")) {
            return word.substring(0, word.length() - 1);
        }
        return word;
    }

    private static String expandContractions(String text) {
        String[] parts = text.split("\\s+");
        StringBuilder out = new StringBuilder();
        for (String part : parts) {
            if (!out.isEmpty()) {
                out.append(' ');
            }
            String mapped = CONTRACTIONS.get(part);
            out.append(mapped != null ? mapped : part);
        }
        return out.toString();
    }

    private static Map<String, String> contractions() {
        Map<String, String> map = new LinkedHashMap<>();
        map.put("i'm", "i am");
        map.put("you're", "you are");
        map.put("he's", "he is");
        map.put("she's", "she is");
        map.put("it's", "it is");
        map.put("we're", "we are");
        map.put("they're", "they are");
        map.put("i've", "i have");
        map.put("you've", "you have");
        map.put("we've", "we have");
        map.put("they've", "they have");
        map.put("i'll", "i will");
        map.put("you'll", "you will");
        map.put("he'll", "he will");
        map.put("she'll", "she will");
        map.put("we'll", "we will");
        map.put("they'll", "they will");
        map.put("i'd", "i would");
        map.put("you'd", "you would");
        map.put("he'd", "he would");
        map.put("she'd", "she would");
        map.put("we'd", "we would");
        map.put("they'd", "they would");
        map.put("isn't", "is not");
        map.put("aren't", "are not");
        map.put("wasn't", "was not");
        map.put("weren't", "were not");
        map.put("don't", "do not");
        map.put("doesn't", "does not");
        map.put("didn't", "did not");
        map.put("haven't", "have not");
        map.put("hasn't", "has not");
        map.put("hadn't", "had not");
        map.put("won't", "will not");
        map.put("wouldn't", "would not");
        map.put("can't", "cannot");
        map.put("couldn't", "could not");
        map.put("shouldn't", "should not");
        map.put("mustn't", "must not");
        map.put("let's", "let us");
        map.put("that's", "that is");
        map.put("there's", "there is");
        map.put("here's", "here is");
        map.put("what's", "what is");
        map.put("who's", "who is");
        return Map.copyOf(map);
    }

    private static Map<String, String> numbers() {
        Map<String, String> map = new LinkedHashMap<>();
        String[] words = {
            "zero",
            "one",
            "two",
            "three",
            "four",
            "five",
            "six",
            "seven",
            "eight",
            "nine",
            "ten",
            "eleven",
            "twelve",
            "thirteen",
            "fourteen",
            "fifteen",
            "sixteen",
            "seventeen",
            "eighteen",
            "nineteen",
            "twenty"
        };
        for (int i = 0; i < words.length; i++) {
            map.put(Integer.toString(i), words[i]);
        }
        return Map.copyOf(map);
    }

    private static Map<String, String> irregular() {
        Map<String, String> map = new LinkedHashMap<>();
        map.put("was", "be");
        map.put("were", "be");
        map.put("been", "be");
        map.put("am", "be");
        map.put("is", "be");
        map.put("are", "be");
        map.put("did", "do");
        map.put("done", "do");
        map.put("does", "do");
        map.put("had", "have");
        map.put("has", "have");
        map.put("went", "go");
        map.put("gone", "go");
        map.put("goes", "go");
        map.put("said", "say");
        map.put("says", "say");
        map.put("made", "make");
        map.put("makes", "make");
        map.put("took", "take");
        map.put("taken", "take");
        map.put("came", "come");
        map.put("comes", "come");
        map.put("got", "get");
        map.put("gets", "get");
        map.put("gave", "give");
        map.put("given", "give");
        map.put("knew", "know");
        map.put("known", "know");
        map.put("thought", "think");
        map.put("saw", "see");
        map.put("seen", "see");
        map.put("left", "leave");
        map.put("leaves", "leave");
        map.put("kept", "keep");
        map.put("keeps", "keep");
        map.put("felt", "feel");
        map.put("feels", "feel");
        map.put("found", "find");
        map.put("finds", "find");
        map.put("told", "tell");
        map.put("tells", "tell");
        map.put("became", "become");
        map.put("becomes", "become");
        map.put("brought", "bring");
        map.put("brings", "bring");
        map.put("began", "begin");
        map.put("begun", "begin");
        map.put("ran", "run");
        map.put("runs", "run");
        map.put("wrote", "write");
        map.put("written", "write");
        map.put("spoke", "speak");
        map.put("spoken", "speak");
        map.put("children", "child");
        map.put("men", "man");
        map.put("women", "woman");
        map.put("people", "person");
        return Map.copyOf(map);
    }
}
