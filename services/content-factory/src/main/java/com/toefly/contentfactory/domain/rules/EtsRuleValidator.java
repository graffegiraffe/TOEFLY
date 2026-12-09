package com.toefly.contentfactory.domain.rules;

import static com.toefly.contentfactory.domain.draft.Tree.maps;
import static com.toefly.contentfactory.domain.draft.Tree.text;

import com.toefly.contentfactory.domain.draft.AssembledSet;
import com.toefly.contentfactory.domain.draft.Tree;
import com.toefly.contentfactory.domain.metrics.TextMetrics;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Deterministic ETS rules of docs/08-content-pipeline.md §8.4 per task type, the common rules of closed items and
 * the profile bounds of §8.2. Hard rules fail the attempt and go back to the generator as feedback.
 */
public final class EtsRuleValidator {

    static final Set<String> GENRES =
            Set.of("EMAIL", "NOTICE", "MENU", "CHAT", "SOCIAL_POST", "ADVERTISEMENT", "SCHEDULE");
    static final Set<String> PASSAGE_SUBSKILLS = Set.of("FACTUAL", "VOCABULARY", "RHETORICAL_PURPOSE", "INFERENCE");
    static final Set<String> DAILY_SUBSKILLS = Set.of("MAIN_IDEA", "DETAIL", "INFERENCE", "PURPOSE", "VOCABULARY");
    static final Set<String> LISTENING_SUBSKILLS =
            Set.of("MAIN_IDEA", "DETAIL", "INFERENCE", "ATTITUDE", "FUNCTION", "PURPOSE");
    static final Set<String> TALK_SUBSKILLS = Set.of("MAIN_IDEA", "DETAIL", "FUNCTION", "ATTITUDE", "INFERENCE");
    static final List<String> INTERVIEW_ORDER =
            List.of("PERSONAL_EXPERIENCE", "PREFERENCE", "FUTURE_OPINION", "ABSTRACT_OPINION");

    /** Features whose hard profile bounds fail an attempt; the others only warn and give z-scores. */
    static final Set<String> HARD_FEATURES = Set.of(Features.WORD_COUNT, Features.TURNS);

    private static final Pattern ALL_OF = Pattern.compile("(?i)\\b(all|none|both) of the (above|options|answers)\\b");
    private static final Pattern MARKDOWN = Pattern.compile("(\\*\\*|__|`|^#{1,6} |\\[[^]]+]\\()", Pattern.MULTILINE);
    private static final Pattern EMOJI = Pattern.compile("[\\x{1F300}-\\x{1FAFF}\\x{2600}-\\x{27BF}]");
    private static final Pattern DIGIT = Pattern.compile("\\d");
    private static final Pattern ACRONYM = Pattern.compile("\\b[A-Z]{2,}\\b");
    private static final Pattern PARENTHESES = Pattern.compile("[(\\[][^)\\]]*[)\\]]");
    private static final Pattern DATE = Pattern.compile(
            "(?i)\\b(monday|tuesday|wednesday|thursday|friday|saturday|sunday|tomorrow|tonight|today|next week"
                    + "|this week|weekend|january|february|march|april|june|july|august|september|october"
                    + "|november|december|\\d{1,2}(st|nd|rd|th))\\b");
    private static final Pattern TIME = Pattern.compile(
            "(?i)\\b(\\d{1,2}(:\\d{2})?\\s?(a\\.?m\\.?|p\\.?m\\.?)|noon|midnight|o'clock|morning|afternoon|evening"
                    + "|(one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve)\\s+(o'clock|thirty|fifteen"
                    + "|forty-five|a\\.m\\.|p\\.m\\.))\\b");
    private static final Pattern PLACE = Pattern.compile(
            "(?i)\\b(room|hall|building|center|centre|library|office|lab|laboratory|cafeteria|auditorium|gym"
                    + "|lounge|campus|lobby|union|stadium|theater|theatre|quad|dormitory|dorm|bookstore|floor)\\b");
    private static final Pattern INTRO = Pattern.compile(
            "(?i)\\b(today|let's|let us|in this (lecture|class|talk)|we('ll| will) (look|talk|discuss)|last time)\\b");
    private static final Pattern TRANSITION = Pattern.compile(
            "(?i)\\b(however|now|next|another|first|second|finally|so|in contrast|on the other hand|for example"
                    + "|for instance|this means|as a result)\\b");

    private EtsRuleValidator() {}

    public static RuleReport check(AssembledSet set, TaskProfile profile) {
        List<Violation> v = new ArrayList<>();
        Map<String, Object> payload = set.payload();
        Map<String, Object> stimulus = Tree.map(payload, "stimulus");
        List<Map<String, Object>> items = maps(payload, "items");
        hygiene(payload, v);
        switch (set.taskType()) {
            case COMPLETE_THE_WORDS -> completeTheWords(stimulus, items, v);
            case READ_DAILY_LIFE -> dailyLife(stimulus, items, v);
            case READ_ACADEMIC_PASSAGE -> passage(stimulus, items, v);
            case LISTEN_CHOOSE_RESPONSE -> chooseResponse(items, v);
            case LISTEN_CONVERSATION -> conversation(stimulus, items, v);
            case LISTEN_ANNOUNCEMENT -> announcement(stimulus, items, v);
            case LISTEN_ACADEMIC_TALK -> talk(stimulus, items, v);
            case BUILD_A_SENTENCE -> buildSentence(items, v);
            case WRITE_EMAIL -> email(stimulus, items, v);
            case WRITE_ACADEMIC_DISCUSSION -> discussion(stimulus, items, v);
            case LISTEN_AND_REPEAT -> listenAndRepeat(items, v);
            case TAKE_AN_INTERVIEW -> interview(items, v);
        }
        if (set.taskType().solveKind() == com.toefly.contentfactory.domain.task.SolveKind.CHOICE) {
            closedItems(set.stimulusText(), items, v);
        }
        if (set.taskType().section() == com.toefly.contentfactory.domain.task.Section.LISTENING) {
            spokenText(set.stimulusText(), v);
        }
        Map<String, Double> features = Features.of(set.taskType(), payload);
        Map<String, Double> z = new LinkedHashMap<>();
        profile(profile, features, z, v);
        return new RuleReport(v, features, z);
    }

    // ---- common ----

    static void hygiene(Map<String, Object> payload, List<Violation> v) {
        String all = Tree.strings(payload);
        if (MARKDOWN.matcher(all).find()) {
            v.add(Violation.fail("common.markdown", "Texts must be plain: no Markdown (**, `, #, links)."));
        }
        if (EMOJI.matcher(all).find()) {
            v.add(Violation.fail("common.emoji", "Texts must not contain emoji."));
        }
    }

    static void closedItems(String stimulus, List<Map<String, Object>> items, List<Violation> v) {
        String flat = normalize(stimulus);
        for (Map<String, Object> item : items) {
            int ordinal = ordinal(item);
            List<Map<String, Object>> options = maps(item, "options");
            if (options.size() != 4) {
                v.add(Violation.fail("mcq.options", "Item " + ordinal + " must have exactly 4 options."));
                continue;
            }
            Set<String> texts = new HashSet<>();
            for (Map<String, Object> option : options) {
                String t = text(option, "text");
                if (!texts.add(sameKey(t))) {
                    v.add(Violation.fail("mcq.duplicate-option", "Item " + ordinal + " repeats an option."));
                }
                if (ALL_OF.matcher(t).find()) {
                    v.add(Violation.fail(
                            "mcq.all-of-the-above", "Item " + ordinal + " uses an 'all/none of the above' option."));
                }
                if (text(option, "rationale").length() < 10) {
                    v.add(Violation.fail("mcq.rationale", "Item " + ordinal + " needs a rationale for every option."));
                }
            }
            String key = text(item, "answerKey");
            options.stream().filter(o -> key.equals(text(o, "key"))).findFirst().ifPresent(correct -> {
                int run = longestRun(normalize(text(correct, "text")), flat);
                if (run > 6) {
                    v.add(Violation.fail(
                            "mcq.copied-answer",
                            "The correct option of item " + ordinal + " copies " + run
                                    + " words in a row from the text; paraphrase it."));
                }
            });
            if (text(item, "prompt").toLowerCase(Locale.ROOT).contains("as stated above")) {
                v.add(Violation.warn("mcq.cue", "Item " + ordinal + " points at the text without a reference."));
            }
        }
    }

    static void spokenText(String transcript, List<Violation> v) {
        if (DIGIT.matcher(transcript).find()) {
            v.add(Violation.warn(
                    "listening.digits", "Spoken text should write numbers, dates and times as words for TTS."));
        }
        if (PARENTHESES.matcher(transcript).find()) {
            v.add(Violation.fail("listening.stage-directions", "The transcript must not contain remarks in brackets."));
        }
    }

    static void profile(TaskProfile profile, Map<String, Double> features, Map<String, Double> z, List<Violation> v) {
        for (Map.Entry<String, Double> feature : features.entrySet()) {
            FeatureStats stats = profile.features().get(feature.getKey());
            if (stats == null) {
                continue;
            }
            double value = feature.getValue();
            z.put(feature.getKey(), stats.z(value));
            boolean hardOut = value < stats.hardLow() || value > stats.hardHigh();
            boolean softOut = value < stats.softLow() || value > stats.softHigh();
            String range =
                    String.format(Locale.ROOT, "%.2f is outside %.2f–%.2f", value, stats.softLow(), stats.softHigh());
            if (hardOut && HARD_FEATURES.contains(feature.getKey()) && !profile.unverified()) {
                v.add(Violation.fail("profile." + feature.getKey(), feature.getKey() + " " + range + " of real sets."));
            } else if (softOut) {
                v.add(Violation.warn("profile." + feature.getKey(), feature.getKey() + " " + range + " of real sets."));
            }
        }
    }

    // ---- Reading ----

    static void completeTheWords(Map<String, Object> stimulus, List<Map<String, Object>> items, List<Violation> v) {
        if (items.size() != 10) {
            v.add(Violation.fail("ctw.gap-count", "Complete the Words needs exactly 10 gaps."));
        }
        int words = ((Number) stimulus.getOrDefault("wordCount", 0)).intValue();
        // Canon 70–100 words (docs/08 §8.4); the real sets have 66–81, so the hard rule is wider and the profile
        // gives the soft bounds.
        if (words < 60 || words > 110) {
            v.add(Violation.fail("ctw.length", "The paragraph must have about 70–100 words; it has " + words + "."));
        }
        for (Map<String, Object> item : items) {
            if (text(item, "prefix").isEmpty() || text(item, "suffix").isEmpty()) {
                v.add(Violation.fail("ctw.gap", "Every gap keeps at least one visible letter."));
            }
        }
    }

    static void dailyLife(Map<String, Object> stimulus, List<Map<String, Object>> items, List<Violation> v) {
        String genre = text(stimulus, "genre");
        if (!GENRES.contains(genre)) {
            v.add(Violation.fail("rdl.genre", "Genre must be one of " + GENRES + "."));
        }
        if (items.size() < 2 || items.size() > 3) {
            v.add(Violation.fail("rdl.questions", "A daily-life text has 2 or 3 questions."));
        }
        subskills(items, DAILY_SUBSKILLS, v);
        if ("EMAIL".equals(genre)) {
            String body = text(stimulus, "body");
            if (!body.matches("(?is)^(dear|hi|hello|good (morning|afternoon)|to)\\b.*")) {
                v.add(Violation.warn("rdl.email-greeting", "An email starts with a greeting to its reader."));
            }
        }
    }

    static void passage(Map<String, Object> stimulus, List<Map<String, Object>> items, List<Violation> v) {
        if (items.size() < 4 || items.size() > 6) {
            v.add(Violation.fail("rap.questions", "An academic passage has 4 to 6 questions."));
        }
        subskills(items, PASSAGE_SUBSKILLS, v);
        Map<String, Integer> perSubskill = new HashMap<>();
        items.forEach(i -> perSubskill.merge(text(i, "subskill"), 1, Integer::sum));
        perSubskill.forEach((subskill, count) -> {
            if (!"FACTUAL".equals(subskill) && count > 2) {
                v.add(Violation.fail("rap.subskill-repeat", "At most 2 questions of type " + subskill + "."));
            }
        });
        String all = String.join(" ", Tree.texts(stimulus, "paragraphs"));
        for (Map<String, Object> item : items) {
            Map<String, Object> target = Tree.map(item, "targetWord");
            if (!target.isEmpty()) {
                String word = text(target, "text");
                long count = Pattern.compile("(?i)\\b" + Pattern.quote(word) + "\\b")
                        .matcher(all)
                        .results()
                        .count();
                if (count != 1) {
                    v.add(Violation.fail(
                            "rap.target-word",
                            "The word \"" + word + "\" of item " + ordinal(item)
                                    + " must occur exactly once; it occurs " + count + " times."));
                }
            }
        }
    }

    // ---- Listening ----

    static void chooseResponse(List<Map<String, Object>> items, List<Violation> v) {
        if (items.size() < 3 || items.size() > 8) {
            v.add(Violation.fail("lcr.items", "Listen and Choose a Response has 3 to 8 items."));
        }
        for (Map<String, Object> item : items) {
            int words = TextMetrics.words(text(item, "transcript")).size();
            if (words > 25) {
                v.add(Violation.fail(
                        "lcr.utterance",
                        "The line of item " + ordinal(item) + " has " + words + " words; at most 25."));
            }
            Set<String> starts = new HashSet<>();
            for (Map<String, Object> option : maps(item, "options")) {
                List<String> w = TextMetrics.words(normalize(text(option, "text")));
                if (w.size() >= 3 && !starts.add(String.join(" ", w.subList(0, 3)))) {
                    v.add(Violation.fail(
                            "lcr.same-start",
                            "Options of item " + ordinal(item) + " start with the same three words."));
                }
            }
        }
    }

    static void conversation(Map<String, Object> stimulus, List<Map<String, Object>> items, List<Violation> v) {
        Set<String> speakers = speakerIds(stimulus);
        if (!speakers.equals(Set.of("A", "B"))) {
            v.add(Violation.fail("lc.speakers", "A conversation has exactly two speakers A and B."));
        }
        List<Map<String, Object>> lines = maps(stimulus, "transcript");
        Set<String> heard = new HashSet<>();
        lines.forEach(l -> heard.add(text(l, "speaker")));
        if (!heard.equals(speakers)) {
            v.add(Violation.fail("lc.turns", "Both speakers must talk, and only they."));
        }
        // docs/08 §8.4: "6–14 turns (by the profile)"; the real sets have 4–7 turns, so 4 is the hard floor.
        if (lines.size() < 4 || lines.size() > 14) {
            v.add(Violation.fail("lc.turns", "A conversation has 4 to 14 turns; it has " + lines.size() + "."));
        }
        questionCount(items, 2, v);
        subskills(items, LISTENING_SUBSKILLS, v);
    }

    static void announcement(Map<String, Object> stimulus, List<Map<String, Object>> items, List<Violation> v) {
        if (speakerIds(stimulus).size() != 1) {
            v.add(Violation.fail("la.speakers", "An announcement has one speaker."));
        }
        questionCount(items, 2, v);
        subskills(items, LISTENING_SUBSKILLS, v);
        String text = String.join(
                " ",
                maps(stimulus, "transcript").stream().map(l -> text(l, "text")).toList());
        int found = (DATE.matcher(text).find() ? 1 : 0)
                + (TIME.matcher(text).find() ? 1 : 0)
                + (PLACE.matcher(text).find() ? 1 : 0);
        if (found < 2) {
            v.add(Violation.fail("la.when-where", "An announcement names at least two of a date, a time and a place."));
        }
    }

    static void talk(Map<String, Object> stimulus, List<Map<String, Object>> items, List<Violation> v) {
        if (speakerIds(stimulus).size() != 1) {
            v.add(Violation.fail("lat.speakers", "An academic talk has one lecturer."));
        }
        questionCount(items, 4, v);
        subskills(items, TALK_SUBSKILLS, v);
        String text = String.join(
                " ",
                maps(stimulus, "transcript").stream().map(l -> text(l, "text")).toList());
        if (!INTRO.matcher(text).find()) {
            v.add(Violation.warn("lat.intro", "The talk should open with an introduction of the topic."));
        }
        if (!TRANSITION.matcher(text).find()) {
            v.add(Violation.fail("lat.transition", "The talk needs discourse markers that move between points."));
        }
    }

    // ---- Writing ----

    static void buildSentence(List<Map<String, Object>> items, List<Violation> v) {
        if (items.size() < 5 || items.size() > 10) {
            v.add(Violation.fail("bas.items", "Build a Sentence has 5 to 10 sentences."));
        }
        for (Map<String, Object> item : items) {
            int ordinal = ordinal(item);
            List<Map<String, Object>> chunks = maps(item, "chunks");
            List<String> key = Tree.texts(item, "answerKey");
            if (chunks.size() < 4 || chunks.size() > 9) {
                v.add(Violation.fail("bas.chunks", "Sentence " + ordinal + " needs 4 to 9 chunks."));
            }
            if (key.size() < 3 || key.size() > 7) {
                v.add(Violation.fail("bas.slots", "Sentence " + ordinal + " needs 3 to 7 movable chunks."));
            }
            if (chunks.size() - key.size() > 1) {
                v.add(Violation.fail("bas.extra", "Sentence " + ordinal + " has more than one extra chunk."));
            }
            Set<String> texts = new HashSet<>();
            for (Map<String, Object> chunk : chunks) {
                if (!texts.add(sameKey(text(chunk, "text")))) {
                    v.add(Violation.fail(
                            "bas.duplicate-chunk",
                            "Sentence " + ordinal + " repeats a chunk, so the order is ambiguous."));
                }
            }
            if (text(item, "contextLine").isEmpty()) {
                v.add(Violation.fail("bas.context", "Sentence " + ordinal + " needs a context line."));
            }
            boolean fixed = maps(item, "template").stream().anyMatch(t -> "FIXED".equals(text(t, "kind")));
            if (!fixed) {
                v.add(Violation.warn("bas.fixed", "Sentence " + ordinal + " has no given words."));
            }
        }
    }

    static void email(Map<String, Object> stimulus, List<Map<String, Object>> items, List<Violation> v) {
        if (maps(stimulus, "bullets").size() != 3) {
            v.add(Violation.fail("email.bullets", "The email task has exactly 3 points."));
        }
        if (text(Tree.map(stimulus, "recipient"), "name").isEmpty()) {
            v.add(Violation.fail("email.recipient", "The email task names its recipient."));
        }
        int words = TextMetrics.words(Features.modelAnswer(items)).size();
        if (words < 80) {
            v.add(Violation.fail(
                    "email.model-answer", "The model email needs at least 80 words; it has " + words + "."));
        }
    }

    static void discussion(Map<String, Object> stimulus, List<Map<String, Object>> items, List<Violation> v) {
        List<Map<String, Object>> students = maps(stimulus, "students");
        if (students.size() != 2) {
            v.add(Violation.fail("discussion.students", "The discussion has exactly two student posts."));
        } else if (normalize(text(students.get(0), "post")).equals(normalize(text(students.get(1), "post")))) {
            v.add(Violation.fail("discussion.positions", "The two students take different positions."));
        }
        if (!text(Tree.map(stimulus, "professor"), "post").contains("?")) {
            v.add(Violation.fail("discussion.question", "The professor's post asks a question."));
        }
        int words = TextMetrics.words(Features.modelAnswer(items)).size();
        if (words < 100) {
            v.add(Violation.fail(
                    "discussion.model-answer", "The model answer needs at least 100 words; it has " + words + "."));
        }
    }

    // ---- Speaking ----

    static void listenAndRepeat(List<Map<String, Object>> items, List<Violation> v) {
        if (items.size() != 7) {
            v.add(Violation.fail("repeat.count", "Listen and Repeat has exactly 7 sentences."));
        }
        int previous = 0;
        for (Map<String, Object> item : items) {
            String sentence = text(item, "text");
            int words = TextMetrics.words(sentence).size();
            if (words < 3 || words > 25) {
                v.add(Violation.fail("repeat.length", "Sentence " + ordinal(item) + " must have 3–25 words."));
            }
            if (words < previous - 2) {
                v.add(Violation.fail(
                        "repeat.growth", "Sentences get longer: sentence " + ordinal(item) + " is too short."));
            }
            if (DIGIT.matcher(sentence).find() || ACRONYM.matcher(sentence).find()) {
                v.add(Violation.fail(
                        "repeat.pronounceable", "Sentence " + ordinal(item) + " has digits or abbreviations."));
            }
            previous = Math.max(previous, words);
        }
    }

    static void interview(List<Map<String, Object>> items, List<Violation> v) {
        List<String> kinds = items.stream().map(i -> text(i, "questionType")).toList();
        if (!kinds.equals(INTERVIEW_ORDER)) {
            v.add(Violation.fail(
                    "interview.order",
                    "The 4 questions go PERSONAL_EXPERIENCE, PREFERENCE, FUTURE_OPINION, ABSTRACT_OPINION."));
        }
        for (Map<String, Object> item : items) {
            if (text(Tree.map(item, "modelAnswer"), "text").isEmpty()) {
                v.add(Violation.fail("interview.model-answer", "Question " + ordinal(item) + " needs a model answer."));
            }
        }
    }

    // ---- helpers ----

    static void questionCount(List<Map<String, Object>> items, int expected, List<Violation> v) {
        if (items.size() != expected) {
            v.add(Violation.fail("questions.count", "This task has exactly " + expected + " questions."));
        }
    }

    static void subskills(List<Map<String, Object>> items, Set<String> allowed, List<Violation> v) {
        for (Map<String, Object> item : items) {
            String subskill = text(item, "subskill");
            if (!allowed.contains(subskill)) {
                v.add(Violation.fail(
                        "questions.subskill",
                        "Item " + ordinal(item) + " has subskill " + subskill + "; use " + allowed + "."));
            }
        }
    }

    static Set<String> speakerIds(Map<String, Object> stimulus) {
        Set<String> ids = new HashSet<>();
        maps(stimulus, "speakers").forEach(s -> ids.add(text(s, "id")));
        return ids;
    }

    static int ordinal(Map<String, Object> item) {
        Object ordinal = item.get("ordinal");
        return ordinal instanceof Number n ? n.intValue() : 0;
    }

    /**
     * Two options or chunks are the same when they read the same: case, spacing and end punctuation aside. Digits
     * count, so "3:00 p.m." and "4:30 p.m." or "$12" and "$15" differ, unlike in {@link #normalize}.
     */
    static String sameKey(String text) {
        return text.toLowerCase(Locale.ROOT)
                .replace('’', '\'')
                .replaceAll("\\s+", " ")
                .replaceAll("^[\\p{Punct}\\s]+|[\\p{Punct}\\s]+$", "");
    }

    static String normalize(String text) {
        return String.join(" ", TextMetrics.words(text.toLowerCase(Locale.ROOT).replace('’', '\'')));
    }

    /** Longest run of consecutive words of {@code part} that also occurs in {@code text} (both normalised). */
    static int longestRun(String part, String text) {
        List<String> a = List.of(part.split(" "));
        String padded = " " + text + " ";
        int best = 0;
        for (int i = 0; i < a.size(); i++) {
            for (int j = i + best + 1; j <= a.size(); j++) {
                if (padded.contains(" " + String.join(" ", a.subList(i, j)) + " ")) {
                    best = j - i;
                } else {
                    break;
                }
            }
        }
        return best;
    }
}
