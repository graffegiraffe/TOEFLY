package com.toefly.contentfactory.domain.rules;

import static org.assertj.core.api.Assertions.assertThat;

import com.toefly.contentfactory.Drafts;
import com.toefly.contentfactory.adapter.out.profile.ClasspathProfileAdapter;
import com.toefly.contentfactory.domain.draft.AssembledSet;
import com.toefly.contentfactory.domain.draft.PayloadAssembler;
import com.toefly.contentfactory.domain.draft.Tree;
import com.toefly.contentfactory.domain.task.TaskType;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** docs/08 §15.1: a positive and a negative set for every rule of §8.4. */
class EtsRuleValidatorTest {

    static final ClasspathProfileAdapter PROFILES = new ClasspathProfileAdapter();

    @ParameterizedTest
    @EnumSource(TaskType.class)
    @DisplayName("the recorded drafts pass every hard rule and stay within the profiles")
    void recordedDraftsPass(TaskType type) {
        RuleReport report = check(type, draft -> {});

        assertThat(report.failures()).as(type + ": " + report.violations()).isEmpty();
        assertThat(report.features()).containsKeys(Features.WORD_COUNT, Features.FKGL, Features.ITEM_COUNT);
        assertThat(report.z()).isNotEmpty();
    }

    @Test
    void completeTheWordsLength() {
        assertFails(
                TaskType.COMPLETE_THE_WORDS,
                "ctw.length",
                d -> d.put(
                        "paragraph",
                        Tree.text(d, "paragraph") + " " + Tree.text(d, "paragraph") + " " + Tree.text(d, "paragraph")));
    }

    @Test
    void dailyLifeGenreAndQuestions() {
        assertFails(TaskType.READ_DAILY_LIFE, "rdl.genre", d -> d.put("genre", "POEM"));
        assertFails(
                TaskType.READ_DAILY_LIFE,
                "rdl.questions",
                d -> list(d, "questions").removeLast());
        assertFails(
                TaskType.READ_DAILY_LIFE,
                "questions.subskill",
                d -> Tree.maps(d, "questions").getFirst().put("subskill", "INSERT_SENTENCE"));
    }

    @Test
    void passageSubskillsAndTargetWord() {
        assertFails(TaskType.READ_ACADEMIC_PASSAGE, "rap.subskill-repeat", d -> {
            for (Map<String, Object> q : Tree.maps(d, "questions")) {
                if (!"VOCABULARY".equals(q.get("subskill"))) {
                    q.put("subskill", "INFERENCE");
                }
            }
        });
        assertFails(TaskType.READ_ACADEMIC_PASSAGE, "rap.target-word", d -> {
            @SuppressWarnings("unchecked")
            List<Object> paragraphs = (List<Object>) d.get("paragraphs");
            paragraphs.set(0, paragraphs.get(0) + " Few organisms endure such heat.");
        });
    }

    @Test
    @DisplayName("docs/08 §8.4: no 'all of the above', no copied keys, four distinct options")
    void closedItems() {
        assertFails(
                TaskType.READ_DAILY_LIFE,
                "mcq.all-of-the-above",
                d -> firstDistractor(d).put("text", "All of the above"));
        assertFails(
                TaskType.READ_DAILY_LIFE,
                "mcq.copied-answer",
                d -> Tree.map(Tree.maps(d, "questions").getFirst(), "correct")
                        .put("text", "the floors in the weight room are being repaired"));
        assertFails(
                TaskType.READ_DAILY_LIFE,
                "mcq.duplicate-option",
                d -> firstDistractor(d).put("text", "Repair work is being done in one area."));
        assertFails(
                TaskType.READ_DAILY_LIFE,
                "mcq.rationale",
                d -> firstDistractor(d).put("rationale", "No."));
    }

    @Test
    @DisplayName("options that differ only in numbers are distinct; case and end punctuation are not")
    void numericOptionsAreNotDuplicates() {
        assertThat(EtsRuleValidator.sameKey("3:00 p.m.")).isNotEqualTo(EtsRuleValidator.sameKey("4:30 p.m."));
        assertThat(EtsRuleValidator.sameKey("$12")).isNotEqualTo(EtsRuleValidator.sameKey("$15"));
        assertThat(EtsRuleValidator.sameKey("Buy a ticket.")).isEqualTo(EtsRuleValidator.sameKey(" buy a  TICKET"));
        assertThat(EtsRuleValidator.sameKey("The tour’s start"))
                .isEqualTo(EtsRuleValidator.sameKey("the tour's start"));
    }

    @Test
    void plainText() {
        assertFails(TaskType.READ_DAILY_LIFE, "common.markdown", d -> d.put("body", "**Dear** students, see below."));
    }

    @Test
    void chooseResponse() {
        assertFails(
                TaskType.LISTEN_CHOOSE_RESPONSE,
                "lcr.utterance",
                d -> Tree.maps(d, "items")
                        .getFirst()
                        .put("utterance", "word ".repeat(26).strip() + "?"));
        assertFails(TaskType.LISTEN_CHOOSE_RESPONSE, "lcr.same-start", d -> {
            Map<String, Object> item = Tree.maps(d, "items").getFirst();
            Tree.maps(item, "distractors").get(0).put("text", "I think it opens at nine.");
        });
    }

    @Test
    void conversation() {
        assertFails(
                TaskType.LISTEN_CONVERSATION,
                "lc.speakers",
                d -> list(d, "speakers").add(new java.util.LinkedHashMap<>(Map.of("id", "C", "role", "Friend"))));
        assertFails(TaskType.LISTEN_CONVERSATION, "lc.turns", d -> {
            @SuppressWarnings("unchecked")
            List<Object> lines = (List<Object>) d.get("transcript");
            lines.subList(3, lines.size()).clear();
        });
        assertFails(
                TaskType.LISTEN_CONVERSATION,
                "listening.stage-directions",
                d -> Tree.maps(d, "transcript")
                        .getFirst()
                        .put("text", "(laughs) Hi, I need the laptop for a few more days."));
    }

    @Test
    void announcementNamesWhenAndWhere() {
        assertFails(TaskType.LISTEN_ANNOUNCEMENT, "la.when-where", d -> {
            List<Map<String, Object>> lines = Tree.maps(d, "transcript");
            lines.get(0).put("text", "Attention, students. The career fair has been moved because of repairs.");
            lines.get(1).put("text", "Please bring a printed copy of your resume for the employers.");
        });
    }

    @Test
    void talkNeedsTransitions() {
        assertFails(TaskType.LISTEN_ACADEMIC_TALK, "lat.transition", d -> {
            for (Map<String, Object> line : Tree.maps(d, "transcript")) {
                line.put("text", "Birds sing at dawn because the air is calm and cool in the early morning hours.");
            }
        });
        assertFails(
                TaskType.LISTEN_ACADEMIC_TALK,
                "questions.count",
                d -> list(d, "questions").removeLast());
    }

    @Test
    void buildSentence() {
        assertFails(
                TaskType.BUILD_A_SENTENCE,
                "bas.duplicate-chunk",
                d -> Tree.maps(d, "items").getFirst().put("distractor", "left"));
        assertFails(TaskType.BUILD_A_SENTENCE, "bas.items", d -> {
            @SuppressWarnings("unchecked")
            List<Object> items = (List<Object>) d.get("items");
            items.subList(4, items.size()).clear();
        });
    }

    @Test
    void writing() {
        assertFails(TaskType.WRITE_EMAIL, "email.bullets", d -> {
            @SuppressWarnings("unchecked")
            List<Object> bullets = (List<Object>) d.get("bullets");
            bullets.removeLast();
        });
        assertFails(
                TaskType.WRITE_EMAIL,
                "email.model-answer",
                d -> d.put("modelAnswer", "Dear Mr. Alvarez, please fix it."));
        assertFails(
                TaskType.WRITE_ACADEMIC_DISCUSSION,
                "discussion.question",
                d -> Tree.map(d, "professor")
                        .put(
                                "post",
                                "Many universities require internships, and others keep them optional for students."));
    }

    @Test
    void speaking() {
        assertFails(TaskType.LISTEN_AND_REPEAT, "repeat.pronounceable", d -> {
            @SuppressWarnings("unchecked")
            List<Object> sentences = (List<Object>) d.get("sentences");
            sentences.set(2, "Most visitors start at the NASA exhibit on floor 2.");
        });
        assertFails(TaskType.LISTEN_AND_REPEAT, "repeat.growth", d -> {
            @SuppressWarnings("unchecked")
            List<Object> sentences = (List<Object>) d.get("sentences");
            sentences.set(6, "Thank you all.");
        });
        assertFails(TaskType.TAKE_AN_INTERVIEW, "interview.order", d -> {
            List<Map<String, Object>> q = Tree.maps(d, "questions");
            Object first = q.get(0).get("questionType");
            q.get(0).put("questionType", q.get(1).get("questionType"));
            q.get(1).put("questionType", first);
        });
    }

    @Test
    void profileBoundsWarnOrFail() {
        RuleReport longTalk = check(TaskType.LISTEN_ANNOUNCEMENT, d -> {
            List<Map<String, Object>> lines = Tree.maps(d, "transcript");
            lines.get(1)
                    .put(
                            "text",
                            Tree.text(lines.get(1), "text") + " "
                                    + "The employers will talk with every student who visits the main hall of the Student Union on Thursday. "
                                            .repeat(4));
        });

        assertThat(longTalk.failures()).extracting(Violation::code).contains("profile.wordCount");
        assertThat(longTalk.maxAbsZ()).isGreaterThan(2);
    }

    // ---- helpers ----

    @SuppressWarnings("unchecked")
    static List<Object> list(Map<String, Object> draft, String key) {
        return (List<Object>) draft.get(key);
    }

    static Map<String, Object> firstDistractor(Map<String, Object> draft) {
        return Tree.maps(Tree.maps(draft, "questions").getFirst(), "distractors")
                .getFirst();
    }

    static RuleReport check(TaskType type, Consumer<Map<String, Object>> change) {
        Map<String, Object> draft = Drafts.copy(Drafts.of(type));
        change.accept(draft);
        AssembledSet set = PayloadAssembler.assemble(type, draft, 11);
        return EtsRuleValidator.check(set, PROFILES.profile(type));
    }

    static void assertFails(TaskType type, String code, Consumer<Map<String, Object>> change) {
        RuleReport report = check(type, change);
        assertThat(report.failures())
                .as(report.violations().toString())
                .extracting(Violation::code)
                .contains(code);
        assertThat(report.passed()).isFalse();
    }
}
