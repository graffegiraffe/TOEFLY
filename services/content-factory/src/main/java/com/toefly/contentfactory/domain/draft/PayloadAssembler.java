package com.toefly.contentfactory.domain.draft;

import static com.toefly.contentfactory.domain.draft.Tree.object;
import static com.toefly.contentfactory.domain.draft.Tree.text;

import com.toefly.contentfactory.domain.metrics.TextMetrics;
import com.toefly.contentfactory.domain.task.TaskType;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * Builds the payload of a task type (docs/03-domain-model.md §4, {@code content/schemas/payload}) from the draft of
 * the generator. Everything the generator must not decide is computed here from the seed: the position of the key
 * (options are shuffled, docs/08 §8.4), the gaps of Complete the Words, the chunk ids of Build a Sentence, word
 * counts, the estimated audio length (150 words a minute) and the accent of the TTS refs (docs/12, stage 9,
 * decision 2).
 */
public final class PayloadAssembler {

    static final String[] KEYS = {"A", "B", "C", "D"};
    static final double WORDS_PER_SECOND = 150 / 60.0;
    static final int CTW_GAPS = 10;
    static final String CHOOSE_PROMPT = "Choose the best response.";

    private PayloadAssembler() {}

    public static AssembledSet assemble(TaskType type, Map<String, Object> draft, long seed) {
        String topic = text(draft, "topic");
        if (topic.isEmpty()) {
            throw new DraftException("topic is missing");
        }
        // Neighbouring seeds of java.util.Random start alike; mixing spreads the key positions (docs/08 §8.4).
        Random random = new Random(seed * 0x9E3779B97F4A7C15L + 0x632BE59BD9B4E019L);
        return switch (type) {
            case COMPLETE_THE_WORDS -> completeTheWords(draft, topic);
            case READ_DAILY_LIFE -> dailyLife(draft, topic, random);
            case READ_ACADEMIC_PASSAGE -> academicPassage(draft, topic, random);
            case LISTEN_CHOOSE_RESPONSE -> chooseResponse(draft, topic, random, seed);
            case LISTEN_CONVERSATION, LISTEN_ANNOUNCEMENT, LISTEN_ACADEMIC_TALK ->
                listening(type, draft, topic, random, seed);
            case BUILD_A_SENTENCE -> buildSentence(draft, topic, random);
            case WRITE_EMAIL -> email(draft, topic);
            case WRITE_ACADEMIC_DISCUSSION -> discussion(draft, topic);
            case LISTEN_AND_REPEAT -> listenAndRepeat(draft, topic, seed);
            case TAKE_AN_INTERVIEW -> interview(draft, topic, seed);
        };
    }

    // ---- Reading ----

    static AssembledSet completeTheWords(Map<String, Object> draft, String topic) {
        String paragraph = text(draft, "paragraph").replaceAll("\\s+", " ");
        Gaps gaps = Gaps.of(paragraph);
        List<Object> items = new ArrayList<>();
        List<AssembledSet.ItemMeta> metas = new ArrayList<>();
        for (int i = 0; i < gaps.words().size(); i++) {
            Gap gap = gaps.words().get(i);
            items.add(object(
                    "ordinal", i + 1,
                    "gapId", "g" + (i + 1),
                    "prefix", gap.prefix(),
                    "suffix", gap.suffix(),
                    "fullWord", gap.word(),
                    "answerKey", gap.prefix() + "{" + gap.suffix() + "}",
                    "acceptedAnswers", List.of()));
            metas.add(new AssembledSet.ItemMeta(i + 1, null, true));
        }
        String title = text(draft, "title").isEmpty() ? "Complete the Words" : text(draft, "title");
        Map<String, Object> stimulus = object(
                "title",
                title,
                "markup",
                gaps.markup(),
                "wordCount",
                TextMetrics.words(paragraph).size());
        return new AssembledSet(
                TaskType.COMPLETE_THE_WORDS,
                topic,
                null,
                List.of(TaskType.COMPLETE_THE_WORDS.skillTag("")),
                object("stimulus", stimulus, "items", items),
                metas,
                paragraph,
                null);
    }

    static AssembledSet dailyLife(Map<String, Object> draft, String topic, Random random) {
        String genre = text(draft, "genre").toUpperCase(Locale.ROOT);
        Map<String, Object> stimulus = object("genre", genre, "title", text(draft, "title"));
        Map<String, Object> headers = Tree.map(draft, "headers");
        if (!headers.isEmpty()) {
            Map<String, Object> clean = object();
            headers.forEach((key, value) -> {
                if (value != null && !String.valueOf(value).isBlank()) {
                    clean.put(key, String.valueOf(value).strip());
                }
            });
            stimulus.put("headers", clean);
        }
        StringBuilder text = new StringBuilder();
        List<Map<String, Object>> messages = Tree.maps(draft, "messages");
        if (!messages.isEmpty()) {
            List<Object> out = new ArrayList<>();
            for (Map<String, Object> message : messages) {
                Map<String, Object> m = object("sender", text(message, "sender"));
                if (!text(message, "time").isEmpty()) {
                    m.put("time", text(message, "time"));
                }
                m.put("text", text(message, "text"));
                out.add(m);
                text.append(text(message, "text")).append('\n');
            }
            stimulus.put("messages", out);
        } else {
            String body = text(draft, "body");
            if (body.isEmpty()) {
                throw new DraftException("a daily-life text needs a body or messages");
            }
            stimulus.put("body", body);
            text.append(body);
        }
        String all = text.toString().strip();
        stimulus.put("wordCount", TextMetrics.words(all).size());
        Questions questions = questions(TaskType.READ_DAILY_LIFE, draft, random, all);
        return new AssembledSet(
                TaskType.READ_DAILY_LIFE,
                topic,
                null,
                questions.skills(),
                object("stimulus", stimulus, "items", questions.items()),
                questions.metas(),
                (text(draft, "title") + "\n" + all).strip(),
                null);
    }

    static AssembledSet academicPassage(Map<String, Object> draft, String topic, Random random) {
        List<String> paragraphs = Tree.texts(draft, "paragraphs");
        if (paragraphs.isEmpty()) {
            throw new DraftException("the passage has no paragraphs");
        }
        String all = String.join("\n\n", paragraphs);
        String domain = text(draft, "domain").toUpperCase(Locale.ROOT);
        Map<String, Object> stimulus = object(
                "title",
                text(draft, "title"),
                "domain",
                domain.isEmpty() ? "GENERAL" : domain,
                "paragraphs",
                paragraphs,
                "wordCount",
                TextMetrics.words(all).size());
        Questions questions = questions(TaskType.READ_ACADEMIC_PASSAGE, draft, random, all);
        List<Map<String, Object>> drafted = Tree.maps(draft, "questions");
        for (int i = 0; i < questions.items().size(); i++) {
            Map<String, Object> item = Tree.map(questions.items().get(i));
            if ("VOCABULARY".equals(item.get("subskill"))) {
                String word = text(drafted.get(i), "targetWord");
                if (word.isEmpty()) {
                    throw new DraftException("vocabulary question " + (i + 1) + " has no targetWord");
                }
                item.put("targetWord", targetWord(paragraphs, word, i + 1));
            }
        }
        return new AssembledSet(
                TaskType.READ_ACADEMIC_PASSAGE,
                topic,
                (String) stimulus.get("domain"),
                questions.skills(),
                object("stimulus", stimulus, "items", questions.items()),
                questions.metas(),
                (text(draft, "title") + "\n" + all).strip(),
                null);
    }

    static Map<String, Object> targetWord(List<String> paragraphs, String word, int ordinal) {
        Pattern pattern = Pattern.compile("(?i)\\b" + Pattern.quote(word) + "\\b");
        for (int p = 0; p < paragraphs.size(); p++) {
            Matcher matcher = pattern.matcher(paragraphs.get(p));
            if (matcher.find()) {
                return object(
                        "text", matcher.group(),
                        "paragraph", p,
                        "charStart", matcher.start(),
                        "charEnd", matcher.end());
            }
        }
        throw new DraftException("the target word \"" + word + "\" of question " + ordinal + " is not in the passage");
    }

    // ---- Listening ----

    static AssembledSet chooseResponse(Map<String, Object> draft, String topic, Random random, long seed) {
        Accent accent = Accent.pick(seed);
        List<Map<String, Object>> drafted = Tree.maps(draft, "items");
        if (drafted.isEmpty()) {
            throw new DraftException("there are no items");
        }
        List<Object> items = new ArrayList<>();
        List<AssembledSet.ItemMeta> metas = new ArrayList<>();
        StringBuilder heard = new StringBuilder();
        for (int i = 0; i < drafted.size(); i++) {
            Map<String, Object> d = drafted.get(i);
            String utterance = text(d, "utterance");
            if (utterance.isEmpty()) {
                throw new DraftException("item " + (i + 1) + " has no utterance");
            }
            Map<String, Object> item = choice(d, i + 1, random);
            item.put("prompt", CHOOSE_PROMPT);
            item.put("audio", audio(accent, accent.voice(i % 2 == 0), seconds(utterance)));
            item.put("transcript", utterance);
            items.add(item);
            metas.add(new AssembledSet.ItemMeta(i + 1, null, true));
            heard.append(utterance).append('\n');
        }
        return new AssembledSet(
                TaskType.LISTEN_CHOOSE_RESPONSE,
                topic,
                null,
                List.of(TaskType.LISTEN_CHOOSE_RESPONSE.skillTag("")),
                object("stimulus", object("contextLine", text(draft, "contextLine")), "items", items),
                metas,
                heard.toString().strip(),
                accent);
    }

    static AssembledSet listening(TaskType type, Map<String, Object> draft, String topic, Random random, long seed) {
        Accent accent = Accent.pick(seed);
        List<Map<String, Object>> speakers = Tree.maps(draft, "speakers");
        List<Map<String, Object>> transcript = Tree.maps(draft, "transcript");
        if (speakers.isEmpty() || transcript.isEmpty()) {
            throw new DraftException("the talk needs speakers and a transcript");
        }
        List<Object> outSpeakers = new ArrayList<>();
        boolean firstWoman = true;
        for (int i = 0; i < speakers.size(); i++) {
            Map<String, Object> s = speakers.get(i);
            boolean woman = woman(s);
            if (i == 0) {
                firstWoman = woman;
            }
            String role = type == TaskType.LISTEN_CONVERSATION
                    ? (woman ? "Woman" : "Man")
                    : text(s, "role").toUpperCase(Locale.ROOT).replace(' ', '_');
            outSpeakers.add(object(
                    "id",
                    text(s, "id").toUpperCase(Locale.ROOT),
                    "role",
                    role.isEmpty() ? "SPEAKER" : role,
                    "accent",
                    accent.name()));
        }
        List<Object> lines = new ArrayList<>();
        StringBuilder heard = new StringBuilder();
        for (Map<String, Object> line : transcript) {
            lines.add(object("speaker", text(line, "speaker").toUpperCase(Locale.ROOT), "text", text(line, "text")));
            heard.append(text(line, "text")).append('\n');
        }
        String all = heard.toString().strip();
        Map<String, Object> audio =
                audio(accent, type == TaskType.LISTEN_CONVERSATION ? null : accent.voice(firstWoman), seconds(all));
        Map<String, Object> stimulus = object(
                "contextLine", text(draft, "contextLine"),
                "audio", audio,
                "speakers", outSpeakers,
                "transcript", lines,
                "wordCount", TextMetrics.words(all).size());
        Questions questions = questions(type, draft, random, all);
        return new AssembledSet(
                type,
                topic,
                null,
                questions.skills(),
                object("stimulus", stimulus, "items", questions.items()),
                questions.metas(),
                all,
                accent);
    }

    static boolean woman(Map<String, Object> speaker) {
        String gender = text(speaker, "gender").toUpperCase(Locale.ROOT);
        return !gender.startsWith("M");
    }

    // ---- Writing ----

    static AssembledSet buildSentence(Map<String, Object> draft, String topic, Random random) {
        List<Map<String, Object>> drafted = Tree.maps(draft, "items");
        if (drafted.isEmpty()) {
            throw new DraftException("there are no sentences");
        }
        List<Object> items = new ArrayList<>();
        List<AssembledSet.ItemMeta> metas = new ArrayList<>();
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < drafted.size(); i++) {
            Map<String, Object> d = drafted.get(i);
            items.add(sentence(d, i + 1, random));
            metas.add(new AssembledSet.ItemMeta(i + 1, null, true));
            text.append(text(d, "contextLine"))
                    .append(' ')
                    .append(sentenceOf(d))
                    .append('\n');
        }
        return new AssembledSet(
                TaskType.BUILD_A_SENTENCE,
                topic,
                null,
                List.of(TaskType.BUILD_A_SENTENCE.skillTag("")),
                object("stimulus", object(), "items", items),
                metas,
                text.toString().strip(),
                null);
    }

    static String sentenceOf(Map<String, Object> d) {
        List<String> parts = new ArrayList<>();
        for (Map<String, Object> part : Tree.maps(d, "parts")) {
            parts.add(text(part, "text"));
        }
        return joinParts(parts);
    }

    /** Words joined by spaces; punctuation sticks to the word before it. */
    static String joinParts(List<String> parts) {
        return String.join(" ", parts).replaceAll("\\s+([,.!?;:])", "$1").strip();
    }

    static Map<String, Object> sentence(Map<String, Object> d, int ordinal, Random random) {
        List<Map<String, Object>> parts = Tree.maps(d, "parts");
        List<String> slots = new ArrayList<>();
        for (Map<String, Object> part : parts) {
            if (!Boolean.TRUE.equals(part.get("fixed"))) {
                slots.add(text(part, "text"));
            }
        }
        String distractor = text(d, "distractor");
        List<String> chunkTexts = new ArrayList<>(slots);
        if (!distractor.isEmpty()) {
            chunkTexts.add(distractor);
        }
        if (slots.size() < 2 || chunkTexts.size() > 9) {
            throw new DraftException(
                    "sentence " + ordinal + " needs 2 to 8 movable chunks and at most one extra chunk");
        }
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < chunkTexts.size(); i++) {
            order.add(i);
        }
        java.util.Collections.shuffle(order, random);
        // order.get(position) = index in chunkTexts; the chunk at that position gets id c(position + 1).
        String[] idOf = new String[chunkTexts.size()];
        List<Object> chunks = new ArrayList<>();
        for (int position = 0; position < order.size(); position++) {
            int index = order.get(position);
            idOf[index] = "c" + (position + 1);
            chunks.add(object("id", idOf[index], "text", chunkTexts.get(index)));
        }
        List<Object> template = new ArrayList<>();
        List<String> answer = new ArrayList<>();
        int slot = 0;
        for (Map<String, Object> part : parts) {
            if (Boolean.TRUE.equals(part.get("fixed"))) {
                template.add(object("kind", "FIXED", "text", text(part, "text")));
            } else {
                template.add(object("kind", "SLOT", "slotId", "s" + (slot + 1)));
                answer.add(idOf[slot]);
                slot++;
            }
        }
        Map<String, Object> item = object(
                "ordinal", ordinal,
                "contextLine", text(d, "contextLine"),
                "template", template,
                "chunks", chunks,
                "answerKey", answer,
                "acceptedKeys", List.of());
        item.put("distractorChunkId", distractor.isEmpty() ? null : idOf[chunkTexts.size() - 1]);
        item.put("sentence", sentenceOf(d));
        if (!text(d, "explanation").isEmpty()) {
            item.put("explanation", object("summary", text(d, "explanation")));
        }
        return item;
    }

    static AssembledSet email(Map<String, Object> draft, String topic) {
        List<String> bullets = Tree.texts(draft, "bullets");
        List<Object> outBullets = new ArrayList<>();
        for (int i = 0; i < bullets.size(); i++) {
            outBullets.add(object("id", "b" + (i + 1), "text", bullets.get(i)));
        }
        Map<String, Object> recipient = Tree.map(draft, "recipient");
        Map<String, Object> outRecipient = object("name", text(recipient, "name"));
        if (!text(recipient, "relationship").isEmpty()) {
            outRecipient.put("relationship", text(recipient, "relationship"));
        }
        Map<String, Object> stimulus = object(
                "scenario", text(draft, "scenario"),
                "recipient", outRecipient,
                "subject", text(draft, "subject"),
                "bullets", outBullets,
                "timeLimitSeconds", TaskType.WRITE_EMAIL.fixedSeconds());
        Map<String, Object> item = object(
                "ordinal",
                1,
                "rubricId",
                "ETS_EMAIL_V1",
                "maxScore",
                5,
                "keyPoints",
                bullets,
                "modelAnswers",
                List.of(object("text", text(draft, "modelAnswer"), "source", "AI")));
        String prompt = text(draft, "scenario") + "\n" + String.join("\n", bullets);
        return new AssembledSet(
                TaskType.WRITE_EMAIL,
                topic,
                null,
                List.of(TaskType.WRITE_EMAIL.skillTag("")),
                object("stimulus", stimulus, "items", List.of(item)),
                List.of(new AssembledSet.ItemMeta(1, null, false)),
                prompt,
                null);
    }

    static AssembledSet discussion(Map<String, Object> draft, String topic) {
        Map<String, Object> professor = Tree.map(draft, "professor");
        List<Object> students = new ArrayList<>();
        StringBuilder text = new StringBuilder(text(professor, "post"));
        for (Map<String, Object> student : Tree.maps(draft, "students")) {
            students.add(object("name", text(student, "name"), "post", text(student, "post")));
            text.append('\n').append(text(student, "post"));
        }
        Map<String, Object> stimulus = object(
                "course", text(draft, "course"),
                "professor", object("name", text(professor, "name"), "post", text(professor, "post")),
                "students", students,
                "minWords", 100,
                "timeLimitSeconds", TaskType.WRITE_ACADEMIC_DISCUSSION.fixedSeconds());
        if (text(draft, "course").isEmpty()) {
            stimulus.remove("course");
        }
        List<String> keyPoints = Tree.texts(draft, "keyPoints");
        Map<String, Object> item = object(
                "ordinal",
                1,
                "rubricId",
                "ETS_DISCUSSION_V1",
                "maxScore",
                5,
                "keyPoints",
                keyPoints,
                "modelAnswers",
                List.of(object("text", text(draft, "modelAnswer"), "source", "AI")));
        return new AssembledSet(
                TaskType.WRITE_ACADEMIC_DISCUSSION,
                topic,
                null,
                List.of(TaskType.WRITE_ACADEMIC_DISCUSSION.skillTag("")),
                object("stimulus", stimulus, "items", List.of(item)),
                List.of(new AssembledSet.ItemMeta(1, null, false)),
                text.toString(),
                null);
    }

    // ---- Speaking ----

    static AssembledSet listenAndRepeat(Map<String, Object> draft, String topic, long seed) {
        Accent accent = Accent.pick(seed);
        String voice = accent.voice((seed & 1) == 0);
        String scenario = text(draft, "scenario");
        List<String> sentences = Tree.texts(draft, "sentences");
        List<Object> items = new ArrayList<>();
        List<AssembledSet.ItemMeta> metas = new ArrayList<>();
        for (int i = 0; i < sentences.size(); i++) {
            String sentence = sentences.get(i);
            int words = TextMetrics.words(sentence).size();
            items.add(object(
                    "ordinal",
                    i + 1,
                    "text",
                    sentence,
                    "wordCount",
                    words,
                    "audio",
                    audio(accent, voice, seconds(sentence)),
                    "responseSeconds",
                    words <= 8 ? 8 : words <= 12 ? 10 : 12));
            metas.add(new AssembledSet.ItemMeta(i + 1, null, false));
        }
        Map<String, Object> stimulus =
                object("scenario", scenario, "scenarioAudio", audio(accent, voice, seconds(scenario)));
        return new AssembledSet(
                TaskType.LISTEN_AND_REPEAT,
                topic,
                null,
                List.of(TaskType.LISTEN_AND_REPEAT.skillTag("")),
                object("stimulus", stimulus, "items", items),
                metas,
                scenario + "\n" + String.join("\n", sentences),
                accent);
    }

    static AssembledSet interview(Map<String, Object> draft, String topic, long seed) {
        Accent accent = Accent.pick(seed);
        String scenario = text(draft, "scenario");
        List<Map<String, Object>> questions = Tree.maps(draft, "questions");
        List<Object> items = new ArrayList<>();
        List<AssembledSet.ItemMeta> metas = new ArrayList<>();
        StringBuilder text = new StringBuilder(scenario);
        for (int i = 0; i < questions.size(); i++) {
            Map<String, Object> q = questions.get(i);
            items.add(object(
                    "ordinal", i + 1,
                    "questionType", text(q, "questionType").toUpperCase(Locale.ROOT),
                    "text", text(q, "text"),
                    "audio", audio(accent, null, seconds(text(q, "text"))),
                    "responseSeconds", 45,
                    "modelAnswer", object("text", text(q, "modelAnswer"), "source", "AI")));
            metas.add(new AssembledSet.ItemMeta(i + 1, null, false));
            text.append('\n').append(text(q, "text"));
        }
        Map<String, Object> stimulus =
                object("scenario", scenario, "scenarioAudio", audio(accent, null, seconds(scenario)));
        return new AssembledSet(
                TaskType.TAKE_AN_INTERVIEW,
                topic,
                null,
                List.of(TaskType.TAKE_AN_INTERVIEW.skillTag("")),
                object("stimulus", stimulus, "items", items),
                metas,
                text.toString(),
                accent);
    }

    // ---- shared ----

    record Questions(List<Object> items, List<AssembledSet.ItemMeta> metas, List<String> skills) {}

    static Questions questions(TaskType type, Map<String, Object> draft, Random random, String stimulus) {
        List<Map<String, Object>> drafted = Tree.maps(draft, "questions");
        if (drafted.isEmpty()) {
            throw new DraftException("there are no questions");
        }
        List<Object> items = new ArrayList<>();
        List<AssembledSet.ItemMeta> metas = new ArrayList<>();
        Set<String> skills = new LinkedHashSet<>();
        for (int i = 0; i < drafted.size(); i++) {
            Map<String, Object> d = drafted.get(i);
            String subskill = text(d, "subskill").toUpperCase(Locale.ROOT);
            if (subskill.isEmpty()) {
                throw new DraftException("question " + (i + 1) + " has no subskill");
            }
            Map<String, Object> item = object("ordinal", i + 1, "subskill", subskill);
            item.putAll(choice(d, i + 1, random));
            item.put("ordinal", i + 1);
            items.add(item);
            metas.add(new AssembledSet.ItemMeta(i + 1, subskill, true));
            skills.add(type.skillTag(subskill));
        }
        return new Questions(items, metas, List.copyOf(skills));
    }

    /** {@code prompt}, four options in seeded order with their rationales, the key and the explanation. */
    static Map<String, Object> choice(Map<String, Object> d, int ordinal, Random random) {
        Map<String, Object> correct = Tree.map(d, "correct");
        List<Map<String, Object>> distractors = Tree.maps(d, "distractors");
        if (text(correct, "text").isEmpty() || distractors.size() != 3) {
            throw new DraftException("question " + ordinal + " needs one correct answer and three distractors");
        }
        List<Map<String, Object>> options = new ArrayList<>();
        options.add(correct);
        options.addAll(distractors);
        List<Integer> order = new ArrayList<>(List.of(0, 1, 2, 3));
        java.util.Collections.shuffle(order, random);
        List<Object> out = new ArrayList<>();
        String key = null;
        for (int position = 0; position < 4; position++) {
            Map<String, Object> option = options.get(order.get(position));
            if (order.get(position) == 0) {
                key = KEYS[position];
            }
            out.add(object(
                    "key", KEYS[position], "text", text(option, "text"), "rationale", text(option, "rationale")));
        }
        Map<String, Object> item = object("ordinal", ordinal);
        if (!text(d, "prompt").isEmpty()) {
            item.put("prompt", text(d, "prompt"));
        }
        item.put("options", out);
        item.put("answerKey", key);
        String explanation = text(d, "explanation");
        item.put("explanation", object("summary", explanation.isEmpty() ? text(correct, "rationale") : explanation));
        return item;
    }

    static Map<String, Object> audio(Accent accent, @Nullable String voice, double seconds) {
        Map<String, Object> audio =
                object("durationSeconds", seconds, "durationEstimated", true, "origin", "TTS", "accent", accent.name());
        if (voice != null) {
            audio.put("voiceId", voice);
        }
        return audio;
    }

    /** Estimated speaking time of a text at 150 words a minute, at least one second. */
    static double seconds(String text) {
        double seconds = TextMetrics.words(text).size() / WORDS_PER_SECOND;
        return Math.max(1.0, Math.round(seconds * 10) / 10.0);
    }

    // ---- Complete the Words ----

    record Gap(String word, String prefix, String suffix) {}

    record Gaps(String markup, List<Gap> words) {

        /**
         * After the first sentence the second half of every second word is hidden (ETS rule, docs/08 §8.4): a word
         * that cannot be a gap (shorter than 3 letters, a hyphen or apostrophe, a name inside a sentence) passes its
         * turn to the next word. The last sentence stays whole; exactly ten gaps.
         */
        static Gaps of(String paragraph) {
            List<int[]> sentences = sentenceSpans(paragraph);
            if (sentences.size() < 3) {
                throw new DraftException("the paragraph needs at least three sentences");
            }
            int from = sentences.get(0)[1];
            int to = sentences.get(sentences.size() - 1)[0];
            Set<Integer> sentenceStarts = new java.util.HashSet<>();
            sentences.forEach(span -> sentenceStarts.add(firstWordStart(paragraph, span[0])));
            Matcher word = TextMetrics.WORD_PATTERN.matcher(paragraph);
            StringBuilder markup = new StringBuilder();
            List<Gap> gaps = new ArrayList<>();
            int copied = 0;
            boolean turn = true;
            while (word.find() && gaps.size() < CTW_GAPS) {
                if (word.start() < from || word.end() > to) {
                    continue;
                }
                String w = word.group();
                if (!turn) {
                    turn = true;
                    continue;
                }
                boolean name = Character.isUpperCase(w.charAt(0)) && !sentenceStarts.contains(word.start());
                if (w.length() < 3 || !w.chars().allMatch(Character::isLetter) || name) {
                    continue;
                }
                int visible = Math.max(1, w.length() / 2);
                Gap gap = new Gap(w, w.substring(0, visible), w.substring(visible));
                markup.append(paragraph, copied, word.start())
                        .append(gap.prefix())
                        .append('{')
                        .append(gap.suffix())
                        .append('}');
                copied = word.end();
                gaps.add(gap);
                turn = false;
            }
            if (gaps.size() < CTW_GAPS) {
                throw new DraftException("the middle sentences give only " + gaps.size()
                        + " of 10 gaps; write longer middle sentences of ordinary words");
            }
            markup.append(paragraph.substring(copied));
            return new Gaps(markup.toString(), gaps);
        }

        private static int firstWordStart(String text, int from) {
            Matcher word = TextMetrics.WORD_PATTERN.matcher(text);
            return word.find(from) ? word.start() : from;
        }

        private static List<int[]> sentenceSpans(String text) {
            List<int[]> spans = new ArrayList<>();
            int start = 0;
            for (String sentence : TextMetrics.sentences(text)) {
                int at = text.indexOf(sentence, start);
                if (at < 0) {
                    break;
                }
                spans.add(new int[] {at, at + sentence.length()});
                start = at + sentence.length();
            }
            return spans;
        }
    }
}
