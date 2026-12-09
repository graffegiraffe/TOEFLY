package com.toefly.contentfactory.domain.draft;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.toefly.contentfactory.Drafts;
import com.toefly.contentfactory.domain.task.TaskType;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class PayloadAssemblerTest {

    @ParameterizedTest
    @EnumSource(TaskType.class)
    @DisplayName("the same draft and seed give the same payload")
    void deterministic(TaskType type) {
        var a = PayloadAssembler.assemble(type, Drafts.of(type), 77);
        var b = PayloadAssembler.assemble(type, Drafts.of(type), 77);

        assertThat(a.payload()).isEqualTo(b.payload());
        assertThat(a.items()).isNotEmpty();
        assertThat(a.stimulusText()).isNotBlank();
        assertThat(a.skills()).isNotEmpty();
    }

    @Test
    @DisplayName("docs/08 §8.4: the key position comes from the seed, not from the generator")
    void keyPositionFollowsTheSeed() {
        Set<String> keys = new HashSet<>();
        for (long seed = 0; seed < 40; seed++) {
            var set = PayloadAssembler.assemble(TaskType.READ_DAILY_LIFE, Drafts.of(TaskType.READ_DAILY_LIFE), seed);
            Map<String, Object> first = Tree.maps(set.payload(), "items").getFirst();
            keys.add(Tree.text(first, "answerKey"));
            String key = Tree.text(first, "answerKey");
            String correct = Tree.maps(first, "options").stream()
                    .filter(o -> key.equals(Tree.text(o, "key")))
                    .map(o -> Tree.text(o, "text"))
                    .findFirst()
                    .orElseThrow();
            assertThat(correct).isEqualTo("Repair work is being done in one area.");
        }
        assertThat(keys).containsExactlyInAnyOrder("A", "B", "C", "D");
    }

    @Test
    @DisplayName("docs/08 §8.4: ten gaps hide the second half of every second word after the first sentence")
    void completeTheWordsGaps() {
        var set = PayloadAssembler.assemble(TaskType.COMPLETE_THE_WORDS, Drafts.of(TaskType.COMPLETE_THE_WORDS), 1);
        Map<String, Object> stimulus = Tree.map(set.payload(), "stimulus");
        List<Map<String, Object>> items = Tree.maps(set.payload(), "items");

        assertThat(items).hasSize(10);
        assertThat(Tree.text(stimulus, "markup"))
                .startsWith("Many cities are planting trees along their busiest streets. Tr{ees} provide sh{ade}")
                .endsWith("For these reasons, urban planners now treat trees as a basic part of city design.");
        assertThat(items.getFirst())
                .containsEntry("prefix", "Tr")
                .containsEntry("suffix", "ees")
                .containsEntry("fullWord", "Trees")
                .containsEntry("answerKey", "Tr{ees}");
        // "up" and "on" are too short: the turn passes to "roads".
        assertThat(items.stream().map(i -> Tree.text(i, "fullWord")))
                .contains("roads")
                .doesNotContain("up", "on");
    }

    @Test
    void completeTheWordsNeedsEnoughWords() {
        Map<String, Object> draft = Drafts.copy(Drafts.of(TaskType.COMPLETE_THE_WORDS));
        draft.put("paragraph", "Trees help. They give shade in summer. Cities like them.");

        assertThatThrownBy(() -> PayloadAssembler.assemble(TaskType.COMPLETE_THE_WORDS, draft, 1))
                .isInstanceOf(DraftException.class)
                .hasMessageContaining("of 10 gaps");
    }

    @Test
    @DisplayName("Build a Sentence: slots in order point at shuffled chunk ids; the extra chunk is marked")
    void buildSentenceChunks() {
        var set = PayloadAssembler.assemble(TaskType.BUILD_A_SENTENCE, Drafts.of(TaskType.BUILD_A_SENTENCE), 5);
        Map<String, Object> item = Tree.maps(set.payload(), "items").getFirst();
        Map<String, String> chunkText = new java.util.HashMap<>();
        Tree.maps(item, "chunks").forEach(c -> chunkText.put(Tree.text(c, "id"), Tree.text(c, "text")));

        List<String> answer =
                Tree.texts(item, "answerKey").stream().map(chunkText::get).toList();

        assertThat(answer).containsExactly("still have", "two chapters", "left", "to read.");
        assertThat(chunkText.get(Tree.text(item, "distractorChunkId"))).isEqualTo("reading");
        assertThat(Tree.text(item, "sentence")).isEqualTo("I still have two chapters left to read.");
        assertThat(Tree.maps(item, "template").getFirst())
                .containsEntry("kind", "FIXED")
                .containsEntry("text", "I");
    }

    @Test
    void academicPassageLocatesTheTargetWord() {
        var set =
                PayloadAssembler.assemble(TaskType.READ_ACADEMIC_PASSAGE, Drafts.of(TaskType.READ_ACADEMIC_PASSAGE), 5);
        Map<String, Object> vocabulary = Tree.maps(set.payload(), "items").get(1);
        Map<String, Object> target = Tree.map(vocabulary, "targetWord");
        List<String> paragraphs = Tree.texts(Tree.map(set.payload(), "stimulus"), "paragraphs");

        int paragraph = ((Number) target.get("paragraph")).intValue();
        int start = ((Number) target.get("charStart")).intValue();
        int end = ((Number) target.get("charEnd")).intValue();
        assertThat(paragraphs.get(paragraph).substring(start, end)).isEqualTo("endure");
        assertThat(set.domain()).isEqualTo("LIFE_SCIENCE");
        assertThat(set.skills()).contains("reading.factual", "reading.vocabulary");
    }

    @Test
    void academicPassageRejectsAMissingTargetWord() {
        Map<String, Object> draft = Drafts.copy(Drafts.of(TaskType.READ_ACADEMIC_PASSAGE));
        Tree.maps(draft, "questions").get(1).put("targetWord", "tolerate");

        assertThatThrownBy(() -> PayloadAssembler.assemble(TaskType.READ_ACADEMIC_PASSAGE, draft, 1))
                .isInstanceOf(DraftException.class)
                .hasMessageContaining("not in the passage");
    }

    @Test
    @DisplayName("Listening: TTS refs without url, one accent for the set, women and men keep their voices")
    void listeningAudioRefs() {
        var set = PayloadAssembler.assemble(TaskType.LISTEN_CONVERSATION, Drafts.of(TaskType.LISTEN_CONVERSATION), 3);
        Map<String, Object> stimulus = Tree.map(set.payload(), "stimulus");
        Map<String, Object> audio = Tree.map(stimulus, "audio");

        assertThat(audio)
                .containsEntry("origin", "TTS")
                .containsEntry("durationEstimated", true)
                .doesNotContainKey("url");
        assertThat(audio.get("accent")).isEqualTo(set.accent().name());
        assertThat(Tree.maps(stimulus, "speakers"))
                .extracting(s -> s.get("role"))
                .containsExactly("Woman", "Man");

        var talk =
                PayloadAssembler.assemble(TaskType.LISTEN_ACADEMIC_TALK, Drafts.of(TaskType.LISTEN_ACADEMIC_TALK), 3);
        Map<String, Object> talkAudio = Tree.map(Tree.map(talk.payload(), "stimulus"), "audio");
        assertThat(Tree.text(talkAudio, "voiceId")).isEqualTo(talk.accent().voice(false));
        assertThat(((Number) talkAudio.get("durationSeconds")).doubleValue()).isGreaterThan(60);
    }

    @Test
    void accentsFollowTheWeights() {
        Map<Accent, Integer> counts = new java.util.EnumMap<>(Accent.class);
        for (long seed = 0; seed < 2_000; seed++) {
            counts.merge(Accent.pick(seed), 1, Integer::sum);
        }
        assertThat(counts.get(Accent.US)).isBetween(700, 900);
        assertThat(counts.get(Accent.UK)).isBetween(320, 480);
        assertThat(counts.get(Accent.CA)).isBetween(320, 480);
    }

    @Test
    void openTasksHaveUnscoredItems() {
        var email = PayloadAssembler.assemble(TaskType.WRITE_EMAIL, Drafts.of(TaskType.WRITE_EMAIL), 1);
        var interview = PayloadAssembler.assemble(TaskType.TAKE_AN_INTERVIEW, Drafts.of(TaskType.TAKE_AN_INTERVIEW), 1);

        assertThat(email.items()).allMatch(i -> !i.scored());
        assertThat(Tree.maps(email.payload(), "items").getFirst()).containsEntry("rubricId", "ETS_EMAIL_V1");
        assertThat(interview.items()).hasSize(4).allMatch(i -> !i.scored());
    }

    @Test
    void draftsWithoutTopicOrOptionsAreRejected() {
        Map<String, Object> noTopic = Drafts.copy(Drafts.of(TaskType.READ_DAILY_LIFE));
        noTopic.remove("topic");
        Map<String, Object> twoDistractors = Drafts.copy(Drafts.of(TaskType.READ_DAILY_LIFE));
        Tree.maps(twoDistractors, "questions").getFirst().put("distractors", List.of(Map.of("text", "x")));

        assertThatThrownBy(() -> PayloadAssembler.assemble(TaskType.READ_DAILY_LIFE, noTopic, 1))
                .isInstanceOf(DraftException.class);
        assertThatThrownBy(() -> PayloadAssembler.assemble(TaskType.READ_DAILY_LIFE, twoDistractors, 1))
                .hasMessageContaining("three distractors");
    }
}
