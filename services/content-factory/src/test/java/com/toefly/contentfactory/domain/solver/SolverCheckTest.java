package com.toefly.contentfactory.domain.solver;

import static org.assertj.core.api.Assertions.assertThat;

import com.toefly.contentfactory.Drafts;
import com.toefly.contentfactory.domain.draft.PayloadAssembler;
import com.toefly.contentfactory.domain.task.SolveKind;
import com.toefly.contentfactory.domain.task.TaskType;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** docs/06 §5.8: verdicts of the blind solver. */
class SolverCheckTest {

    static final SolverQuestion Q = new SolverQuestion(
            1, "Why?", List.of("Alpha beta.", "Gamma delta.", "Epsilon zeta.", "Eta theta."), "Gamma delta.");

    @Test
    @DisplayName("the keyed answer with confidence ≥ 0.6 and nothing else plausible passes")
    void pass() {
        SolverResult result = SolverCheck.judge(
                SolveKind.CHOICE, Q, "qwen", new SolverAnswer(1, "B. Gamma delta.", 0.9, List.of()), null, null);

        assertThat(result.verdict()).isEqualTo(SolverVerdict.PASS);
        assertThat(result.agreed()).isTrue();
    }

    @Test
    void unsureOrAnotherPlausibleIsAmbiguous() {
        assertThat(SolverCheck.judge(
                                SolveKind.CHOICE,
                                Q,
                                "qwen",
                                new SolverAnswer(1, "Gamma delta.", 0.4, List.of()),
                                null,
                                null)
                        .verdict())
                .isEqualTo(SolverVerdict.AMBIGUOUS);
        assertThat(SolverCheck.judge(
                                SolveKind.CHOICE,
                                Q,
                                "qwen",
                                new SolverAnswer(1, "gamma DELTA", 0.9, List.of("Eta theta.")),
                                null,
                                null)
                        .verdict())
                .isEqualTo(SolverVerdict.AMBIGUOUS);
    }

    @Test
    @DisplayName("two solvers agreeing against the key: the key is probably wrong")
    void rejectedKey() {
        SolverAnswer first = new SolverAnswer(1, "Eta theta.", 0.8, List.of());
        assertThat(SolverCheck.needsSecond(SolveKind.CHOICE, Q, first)).isTrue();

        SolverResult same = SolverCheck.judge(
                SolveKind.CHOICE,
                Q,
                "qwen",
                first,
                "gpt-oss-20b",
                new SolverAnswer(1, "(D) Eta theta.", 0.7, List.of()));
        SolverResult split = SolverCheck.judge(
                SolveKind.CHOICE, Q, "qwen", first, "gpt-oss-20b", new SolverAnswer(1, "Gamma delta.", 0.7, List.of()));
        SolverResult alone = SolverCheck.judge(SolveKind.CHOICE, Q, "qwen", first, null, null);

        assertThat(same.verdict()).isEqualTo(SolverVerdict.REJECTED_KEY);
        assertThat(same.secondAnswer()).isEqualTo("(D) Eta theta.");
        assertThat(split.verdict()).isEqualTo(SolverVerdict.AMBIGUOUS);
        assertThat(alone.verdict()).isEqualTo(SolverVerdict.AMBIGUOUS);
    }

    @Test
    @DisplayName("a hidden word or a sentence other than the key is ambiguous, never a wrong key")
    void wordsAndOrder() {
        SolverQuestion gap = new SolverQuestion(1, "Gap 1", List.of(), "shade");
        assertThat(SolverCheck.needsSecond(SolveKind.WORDS, gap, new SolverAnswer(1, "shadow", 1, List.of())))
                .isFalse();
        assertThat(SolverCheck.judge(
                                SolveKind.WORDS, gap, "qwen", new SolverAnswer(1, "Shade", 0.3, List.of()), null, null)
                        .verdict())
                .isEqualTo(SolverVerdict.PASS);
        assertThat(SolverCheck.judge(
                                SolveKind.WORDS, gap, "qwen", new SolverAnswer(1, "shadow", 1, List.of()), null, null)
                        .verdict())
                .isEqualTo(SolverVerdict.AMBIGUOUS);
    }

    @Test
    void reportTakesTheWorstVerdict() {
        SolverResult pass = new SolverResult(1, "m", "a", 0.9, List.of(), true, null, null, SolverVerdict.PASS);
        SolverResult ambiguous =
                new SolverResult(2, "m", "b", 0.9, List.of("c"), true, null, null, SolverVerdict.AMBIGUOUS);
        SolverResult key = new SolverResult(3, "m", "d", 0.9, List.of(), false, "n", "d", SolverVerdict.REJECTED_KEY);

        assertThat(new SolverReport(List.of(pass, ambiguous)).verdict()).isEqualTo(SolverVerdict.AMBIGUOUS);
        assertThat(new SolverReport(List.of(pass, key, ambiguous)).verdict()).isEqualTo(SolverVerdict.REJECTED_KEY);
        assertThat(new SolverReport(List.of(pass, ambiguous, key)).agreement()).isEqualTo(0.667);
        assertThat(new SolverReport(List.of()).agreement()).isZero();
    }

    @Test
    @DisplayName("the blind task hides keys: options reshuffled, gaps blanked, chunks without order")
    void blindTasks() {
        var talk =
                PayloadAssembler.assemble(TaskType.LISTEN_ACADEMIC_TALK, Drafts.of(TaskType.LISTEN_ACADEMIC_TALK), 4);
        SolverTask choice = SolverCheck.task(talk, 4);
        assertThat(choice.kind()).isEqualTo(SolveKind.CHOICE);
        assertThat(choice.questions()).hasSize(4);
        assertThat(choice.questions().getFirst().options())
                .contains(choice.questions().getFirst().expected());
        assertThat(choice.material()).contains("Today I want to look at");

        var ctw = PayloadAssembler.assemble(TaskType.COMPLETE_THE_WORDS, Drafts.of(TaskType.COMPLETE_THE_WORDS), 4);
        SolverTask words = SolverCheck.task(ctw, 4);
        assertThat(words.material()).contains("Tr___").doesNotContain("{");
        assertThat(words.questions().getFirst().expected()).isEqualTo("Trees");

        var bas = PayloadAssembler.assemble(TaskType.BUILD_A_SENTENCE, Drafts.of(TaskType.BUILD_A_SENTENCE), 4);
        SolverTask order = SolverCheck.task(bas, 4);
        assertThat(order.questions().getFirst().prompt()).contains("I ___");
        assertThat(order.questions().getFirst().expected()).isEqualTo("I still have two chapters left to read.");

        var lcr = PayloadAssembler.assemble(
                TaskType.LISTEN_CHOOSE_RESPONSE, Drafts.of(TaskType.LISTEN_CHOOSE_RESPONSE), 4);
        assertThat(SolverCheck.task(lcr, 4).questions().getFirst().prompt()).startsWith("The speaker says:");

        var email = PayloadAssembler.assemble(TaskType.WRITE_EMAIL, Drafts.of(TaskType.WRITE_EMAIL), 4);
        assertThat(SolverCheck.task(email, 4).questions()).isEmpty();
    }
}
