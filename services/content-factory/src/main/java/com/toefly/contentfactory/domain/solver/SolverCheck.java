package com.toefly.contentfactory.domain.solver;

import static com.toefly.contentfactory.domain.draft.Tree.maps;
import static com.toefly.contentfactory.domain.draft.Tree.text;

import com.toefly.contentfactory.domain.draft.AssembledSet;
import com.toefly.contentfactory.domain.draft.Tree;
import com.toefly.contentfactory.domain.metrics.TextMetrics;
import com.toefly.contentfactory.domain.task.SolveKind;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import org.jspecify.annotations.Nullable;

/**
 * Builds the blind task of a set and judges the answers by docs/06-ai-agent.md §5.8: the keyed answer with
 * confidence {@code ≥ 0.6} and nothing else plausible passes; another answer asks a second solver, and two solvers
 * agreeing against the key mean the key is probably wrong ({@code REJECTED_KEY}). A hidden word or a sentence order
 * other than the key is {@code AMBIGUOUS}: the generator must keep them unique.
 */
public final class SolverCheck {

    static final double MIN_CONFIDENCE = 0.6;

    private SolverCheck() {}

    public static SolverTask task(AssembledSet set, long seed) {
        SolveKind kind = set.taskType().solveKind();
        Map<String, Object> payload = set.payload();
        Map<String, Object> stimulus = Tree.map(payload, "stimulus");
        List<SolverQuestion> questions = new ArrayList<>();
        Random random = new Random(seed * 31 + 7);
        String material = set.stimulusText();
        switch (kind) {
            case CHOICE -> {
                for (Map<String, Object> item : maps(payload, "items")) {
                    List<String> options = new ArrayList<>();
                    String expected = "";
                    for (Map<String, Object> option : maps(item, "options")) {
                        options.add(text(option, "text"));
                        if (text(option, "key").equals(text(item, "answerKey"))) {
                            expected = text(option, "text");
                        }
                    }
                    Collections.shuffle(options, random);
                    String prompt = text(item, "prompt");
                    if (!text(item, "transcript").isEmpty()) {
                        prompt = "The speaker says: \"" + text(item, "transcript") + "\" " + prompt;
                    }
                    questions.add(new SolverQuestion(ordinal(item), prompt, options, expected));
                }
                if (!text(stimulus, "contextLine").isEmpty()
                        && maps(stimulus, "transcript").isEmpty()) {
                    material = text(stimulus, "contextLine");
                }
            }
            case WORDS -> {
                material = text(stimulus, "markup").replaceAll("\\{([^}]*)}", "___");
                for (Map<String, Object> item : maps(payload, "items")) {
                    String prefix = text(item, "prefix");
                    int missing = text(item, "suffix").length();
                    questions.add(new SolverQuestion(
                            ordinal(item),
                            "Gap " + ordinal(item) + ": the word starts with \"" + prefix + "\" and " + missing
                                    + " letters are missing. Give the whole word.",
                            List.of(),
                            text(item, "fullWord")));
                }
            }
            case ORDER -> {
                material = "Put the chunks in order to answer each context line. One chunk may be extra.";
                for (Map<String, Object> item : maps(payload, "items")) {
                    List<String> chunks = new ArrayList<>();
                    maps(item, "chunks").forEach(c -> chunks.add(text(c, "text")));
                    StringBuilder template = new StringBuilder();
                    for (Map<String, Object> part : maps(item, "template")) {
                        template.append("FIXED".equals(text(part, "kind")) ? text(part, "text") : "___")
                                .append(' ');
                    }
                    questions.add(new SolverQuestion(
                            ordinal(item),
                            "Context: \"" + text(item, "contextLine") + "\" Sentence: "
                                    + template.toString().strip() + " Give the whole sentence.",
                            chunks,
                            text(item, "sentence")));
                }
            }
            case NONE -> {
                // open tasks are not solved
            }
        }
        return new SolverTask(kind, material, questions);
    }

    /** Whether a first answer needs a second solver (only closed choices with a non-keyed answer). */
    public static boolean needsSecond(SolveKind kind, SolverQuestion question, SolverAnswer first) {
        return kind == SolveKind.CHOICE && !matches(kind, question.expected(), first.answer());
    }

    public static SolverResult judge(
            SolveKind kind,
            SolverQuestion question,
            String model,
            SolverAnswer first,
            @Nullable String secondModel,
            @Nullable SolverAnswer second) {
        SolverVerdict verdict;
        boolean agreed = matches(kind, question.expected(), first.answer());
        if (agreed) {
            boolean sure = kind != SolveKind.CHOICE
                    || (first.confidence() >= MIN_CONFIDENCE
                            && first.otherPlausible().isEmpty());
            verdict = sure ? SolverVerdict.PASS : SolverVerdict.AMBIGUOUS;
        } else if (kind == SolveKind.CHOICE
                && second != null
                && !matches(kind, question.expected(), second.answer())
                && matches(kind, first.answer(), second.answer())) {
            verdict = SolverVerdict.REJECTED_KEY;
        } else {
            verdict = SolverVerdict.AMBIGUOUS;
        }
        return new SolverResult(
                question.ordinal(),
                model,
                first.answer(),
                first.confidence(),
                first.otherPlausible(),
                agreed,
                second == null ? null : secondModel,
                second == null ? null : second.answer(),
                verdict);
    }

    static boolean matches(SolveKind kind, String expected, String answer) {
        String a = normalize(stripLetter(answer));
        String e = normalize(expected);
        return !a.isEmpty() && a.equals(e);
    }

    /** {@code "C. Some text"} or {@code "(C) Some text"} → {@code "Some text"}. */
    static String stripLetter(String answer) {
        return answer.strip().replaceFirst("^\\(?[A-Da-d][.)]\\s+", "");
    }

    static String normalize(String text) {
        return String.join(" ", TextMetrics.words(text.toLowerCase(Locale.ROOT).replace('’', '\'')));
    }

    private static int ordinal(Map<String, Object> item) {
        Object ordinal = item.get("ordinal");
        return ordinal instanceof Number n ? n.intValue() : 0;
    }
}
