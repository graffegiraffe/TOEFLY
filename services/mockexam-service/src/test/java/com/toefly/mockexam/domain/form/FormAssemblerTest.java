package com.toefly.mockexam.domain.form;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.toefly.mockexam.domain.exam.TaskType;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class FormAssemblerTest {

    @Test
    @DisplayName("docs/03 §9.1 every module of the TOEFL_2026 forms gets its item count")
    void formsGetTheirItemCounts() {
        for (ExamForm form : ExamForms.all()) {
            AssembledForm assembled = FormAssembler.assemble(form, PoolFixtures.pool(), Map.of(), new Random(7));

            assertThat(assembled.modules()).hasSameSizeAs(form.modules());
            assembled
                    .modules()
                    .forEach(module -> assertThat(module.itemCount())
                            .as(
                                    "%s %s %s",
                                    form.version(),
                                    module.definition().section(),
                                    module.definition().level())
                            .isEqualTo(module.definition().itemCount()));
            assertThat(assembled.warnings()).noneMatch(warning -> warning.contains("items instead of"));
            assertThat(assembled.repeats()).isEmpty();
        }
    }

    @Test
    @DisplayName("INV-EXM-04 a form takes no set twice and no set the learner has seen")
    void noSetTwiceAndNoSeenSet() {
        List<PoolSet> pool = PoolFixtures.pool();
        PoolSet seen = pool.stream()
                .filter(set -> set.taskType() == TaskType.WRITE_EMAIL)
                .findFirst()
                .orElseThrow();

        AssembledForm form = FormAssembler.assemble(
                ExamForms.mockExam(), pool, Map.of(seen.itemSetId(), Instant.EPOCH), new Random(1));

        List<UUID> sets = form.modules().stream()
                .flatMap(module -> module.refs().stream())
                .filter(ref -> !ref.taskType().independentItems())
                .map(ItemRef::itemSetId)
                .toList();
        assertThat(sets).doesNotHaveDuplicates().doesNotContain(seen.itemSetId());
    }

    @Test
    @DisplayName("docs/12 phase 7 decision 2: without unseen sets the oldest seen set repeats and is reported")
    void oldestSeenSetRepeats() {
        List<PoolSet> pool = new ArrayList<>(PoolFixtures.pool());
        pool.removeIf(set -> set.taskType() == TaskType.WRITE_ACADEMIC_DISCUSSION);
        PoolSet older = PoolFixtures.set(TaskType.WRITE_ACADEMIC_DISCUSSION, 1, 0);
        PoolSet newer = PoolFixtures.set(TaskType.WRITE_ACADEMIC_DISCUSSION, 1, 1);
        pool.add(older);
        pool.add(newer);
        Map<UUID, Instant> seen = Map.of(
                older.itemSetId(), Instant.parse("2026-11-02T00:00:00Z"),
                newer.itemSetId(), Instant.parse("2026-11-20T00:00:00Z"));

        AssembledForm form = FormAssembler.assemble(ExamForms.mockExam(), pool, seen, new Random(1));

        ItemRef discussion = form.modules().stream()
                .flatMap(module -> module.refs().stream())
                .filter(ref -> ref.taskType() == TaskType.WRITE_ACADEMIC_DISCUSSION)
                .findFirst()
                .orElseThrow();
        assertThat(discussion.itemSetId()).isEqualTo(older.itemSetId());
        assertThat(discussion.repeat()).isTrue();
        assertThat(form.repeats()).containsExactly(older.itemSetId());
    }

    @Test
    void anEmptyTaskTypeStopsTheAssembly() {
        List<PoolSet> pool = new ArrayList<>(PoolFixtures.pool());
        pool.removeIf(set -> set.taskType() == TaskType.TAKE_AN_INTERVIEW);

        assertThatThrownBy(() -> FormAssembler.assemble(ExamForms.mockExam(), pool, Map.of(), new Random(1)))
                .isInstanceOf(ExamPoolExhaustedException.class);
    }

    @Test
    @DisplayName("the diagnostic takes only the listed ordinals of a subset slot")
    void subsetSlotTakesItsOrdinals() {
        AssembledForm form =
                FormAssembler.assemble(ExamForms.diagnostic(), PoolFixtures.pool(), Map.of(), new Random(3));

        ItemRef sentences = form.modules().stream()
                .flatMap(module -> module.refs().stream())
                .filter(ref -> ref.taskType() == TaskType.BUILD_A_SENTENCE)
                .findFirst()
                .orElseThrow();
        assertThat(sentences.ordinals()).containsExactly(1, 2, 3, 4);
        assertThat(sentences.items()).extracting(PoolItem::ordinal).containsExactly(1, 2, 3, 4);
    }

    @Test
    @DisplayName("a subset slot takes the first items of a set that lacks the listed ordinals")
    void subsetSlotFallsBackToTheFirstItems() {
        List<PoolSet> pool = new ArrayList<>(PoolFixtures.pool().stream()
                .filter(set -> set.taskType() != TaskType.BUILD_A_SENTENCE)
                .toList());
        PoolSet fromTwo = PoolFixtures.set(TaskType.BUILD_A_SENTENCE, 9, 0);
        List<PoolItem> shifted = fromTwo.items().stream()
                .map(item -> new PoolItem(item.itemId(), item.ordinal() + 1, item.b()))
                .toList();
        pool.add(new PoolSet(
                fromTwo.itemSetId(),
                1,
                TaskType.BUILD_A_SENTENCE,
                fromTwo.bMean(),
                9,
                3.0,
                "sentences",
                shifted,
                fromTwo.publishedAt()));

        AssembledForm form = FormAssembler.assemble(ExamForms.demoDiagnostic(), pool, Map.of(), new Random(3));

        ItemRef sentences = form.modules().stream()
                .flatMap(module -> module.refs().stream())
                .filter(ref -> ref.taskType() == TaskType.BUILD_A_SENTENCE)
                .findFirst()
                .orElseThrow();
        assertThat(sentences.items()).extracting(PoolItem::ordinal).containsExactly(2, 3);
        assertThat(sentences.ordinals()).containsExactly(2, 3);
    }
}
