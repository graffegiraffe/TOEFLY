package com.toefly.mockexam.domain.session;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.toefly.mockexam.domain.exam.ModuleLevel;
import com.toefly.mockexam.domain.exam.ModuleStage;
import com.toefly.mockexam.domain.exam.Section;
import com.toefly.mockexam.domain.form.AssembledForm;
import com.toefly.mockexam.domain.form.ExamForm;
import com.toefly.mockexam.domain.form.ExamForms;
import com.toefly.mockexam.domain.form.FormAssembler;
import com.toefly.mockexam.domain.form.ItemRef;
import com.toefly.mockexam.domain.form.PoolFixtures;
import com.toefly.mockexam.domain.form.PoolItem;
import com.toefly.mockexam.domain.scoring.ScoreConversionFixtures;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ExamSessionTest {

    private static final Instant T0 = Instant.parse("2026-12-09T09:00:00Z");
    private static final UUID USER = PoolFixtures.uuid("learner");

    @Test
    @DisplayName("INV-EXM-01 modules go Reading → Listening → Writing → Speaking and only the first is started")
    void modulesFollowTheSectionOrder() {
        ExamSession session = start(ExamForms.mockExam(), 1.0);

        assertThat(session.modules())
                .extracting(SessionModule::section)
                .containsExactly(
                        Section.READING,
                        Section.READING,
                        Section.LISTENING,
                        Section.LISTENING,
                        Section.WRITING,
                        Section.SPEAKING);
        assertThat(session.modules())
                .extracting(SessionModule::stage)
                .containsExactly(
                        ModuleStage.ROUTER,
                        ModuleStage.ADAPTIVE,
                        ModuleStage.ROUTER,
                        ModuleStage.ADAPTIVE,
                        ModuleStage.LINEAR,
                        ModuleStage.LINEAR);
        assertThat(session.status()).isEqualTo(ExamSessionStatus.IN_PROGRESS);
        assertThat(session.current()).contains(session.modules().getFirst());
        assertThat(session.modules().subList(1, 6)).allMatch(m -> m.status() == ModuleStatus.PENDING);
    }

    @Test
    @DisplayName("INV-EXM-02 the module deadline is set by the server and the demo timer scale shortens it")
    void serverDeadlineWithTimerScale() {
        SessionModule full = start(ExamForms.mockExam(), 1.0).modules().getFirst();
        SessionModule demo = start(ExamForms.mockExam(), 0.1).modules().getFirst();

        assertThat(Duration.between(T0, full.deadlineAt())).isEqualTo(Duration.ofMinutes(11));
        assertThat(Duration.between(T0, demo.deadlineAt())).isEqualTo(Duration.ofSeconds(66));
    }

    @Test
    @DisplayName("AC-12.02.2 a router at 60% routes the section to UPPER once and starts that module")
    void routerAtThresholdLeadsToUpper() {
        ExamSession session = start(ExamForms.mockExam(), 1.0);
        SessionModule router = session.modules().get(0);

        session.submitModule(router.id(), results(router, 12), List.of(), false, key("r"), T0.plusSeconds(60), 1.0);

        SessionModule adaptive = session.modules().get(1);
        assertThat(session.routing()).containsEntry(Section.READING, ModuleLevel.UPPER);
        assertThat(adaptive.level()).isEqualTo(ModuleLevel.UPPER);
        assertThat(adaptive.status()).isEqualTo(ModuleStatus.IN_PROGRESS);
        assertThat(adaptive.plan()).isPresent();
    }

    @Test
    @DisplayName("AC-12.02.2 a router below 60% routes the section to LOWER")
    void routerBelowThresholdLeadsToLower() {
        ExamSession session = start(ExamForms.mockExam(), 1.0);
        SessionModule router = session.modules().get(0);

        session.submitModule(router.id(), results(router, 11), List.of(), false, null, T0.plusSeconds(60), 1.0);

        assertThat(session.routing()).containsEntry(Section.READING, ModuleLevel.LOWER);
        assertThat(session.modules().get(1).level()).isEqualTo(ModuleLevel.LOWER);
    }

    @Test
    @DisplayName("INV-EXM-01 only the current module takes answers and submissions; a repeated submit is a no-op")
    void onlyTheCurrentModule() {
        ExamSession session = start(ExamForms.mockExam(), 1.0);
        SessionModule router = session.modules().get(0);
        SessionModule listening = session.modules().get(2);

        assertThatThrownBy(() -> session.requireAnswerable(listening.id(), T0))
                .isInstanceOf(ExamModuleLockedException.class);
        assertThatThrownBy(() -> session.submitModule(listening.id(), List.of(), List.of(), false, null, T0, 1.0))
                .isInstanceOf(ExamModuleLockedException.class);

        UUID key = key("submit");
        assertThat(session.submitModule(router.id(), results(router, 15), List.of(), false, key, T0, 1.0))
                .isFalse();
        assertThat(session.submitModule(router.id(), results(router, 0), List.of(), false, key, T0, 1.0))
                .isTrue();
        assertThat(session.routing()).containsEntry(Section.READING, ModuleLevel.UPPER);
        assertThatThrownBy(() -> session.requireAnswerable(router.id(), T0))
                .isInstanceOf(ExamModuleLockedException.class);
    }

    @Test
    @DisplayName("INV-EXM-02 answers after the deadline and its grace are refused; the module counts as expired")
    void deadline() {
        ExamSession session = start(ExamForms.mockExam(), 1.0);
        SessionModule router = session.modules().getFirst();
        Instant deadline = router.deadlineAt();

        assertThat(session.requireAnswerable(router.id(), deadline.plus(SessionModule.GRACE)))
                .isSameAs(router);
        assertThat(session.expiredModule(deadline.minusSeconds(1))).isEmpty();
        assertThat(session.expiredModule(deadline)).contains(router);
        assertThatThrownBy(() -> session.requireAnswerable(router.id(), deadline.plusSeconds(3)))
                .isInstanceOf(AttemptTimeExpiredException.class);
    }

    @Test
    @DisplayName("AC-12.02.5 «Exit exam» abandons the session, after which nothing is accepted")
    void exitExam() {
        ExamSession session = start(ExamForms.mockExam(), 1.0);
        UUID router = session.modules().getFirst().id();

        session.abandon();

        assertThat(session.status()).isEqualTo(ExamSessionStatus.ABANDONED);
        assertThat(session.current()).isEmpty();
        assertThatThrownBy(() -> session.submitModule(router, List.of(), List.of(), false, null, T0, 1.0))
                .isInstanceOf(ExamSessionClosedException.class);
        assertThatThrownBy(session::abandon).isInstanceOf(ExamSessionClosedException.class);
    }

    @Test
    @DisplayName("AC-12.02.4 a session not finished within 24 hours is stale")
    void staleAfter24Hours() {
        ExamSession session = start(ExamForms.mockExam(), 1.0);

        assertThat(session.stale(T0.plus(Duration.ofHours(24)).minusSeconds(1))).isFalse();
        assertThat(session.stale(T0.plus(Duration.ofHours(24)))).isTrue();
    }

    @Test
    @DisplayName("AC-03.01.4 only the diagnostic may skip Speaking")
    void skipSpeakingOnlyInTheDiagnostic() {
        ExamSession mock = start(ExamForms.mockExam(), 1.0);
        passUntil(mock, Section.SPEAKING);
        UUID speaking = mock.current().orElseThrow().id();

        assertThatThrownBy(() -> mock.submitModule(speaking, List.of(), List.of(), true, null, T0, 1.0))
                .isInstanceOf(SpeakingSkipNotAllowedException.class);

        ExamSession diagnostic = start(ExamForms.diagnostic(), 1.0);
        passUntil(diagnostic, Section.SPEAKING);
        diagnostic.submitModule(diagnostic.current().orElseThrow().id(), List.of(), List.of(), true, null, T0, 1.0);

        ExamResult result = ExamScorer.score(diagnostic, ScoreConversionFixtures.v1(), evaluations(diagnostic, 4));
        assertThat(diagnostic.speakingSkipped()).isTrue();
        assertThat(section(result, Section.SPEAKING).status()).isEqualTo(SectionStatus.SKIPPED);
        assertThat(section(result, Section.READING).status()).isEqualTo(SectionStatus.SCORED);
        assertThat(result.overall()).isNull();
    }

    @Test
    @DisplayName("AC-12.03.3 Writing and Speaking stay Pending until assessment-service evaluates them")
    void productionsPendingUntilEvaluated() {
        ExamSession session = passAll();

        ExamResult result = ExamScorer.score(session, ScoreConversionFixtures.v1(), List.of());
        session.settle(!result.provisional(), T0.plusSeconds(3600));

        assertThat(section(result, Section.READING).status()).isEqualTo(SectionStatus.SCORED);
        assertThat(section(result, Section.LISTENING).status()).isEqualTo(SectionStatus.SCORED);
        assertThat(section(result, Section.WRITING).status()).isEqualTo(SectionStatus.PENDING);
        assertThat(section(result, Section.SPEAKING).status()).isEqualTo(SectionStatus.PENDING);
        assertThat(result.overall()).isNull();
        assertThat(result.cefr()).isNull();
        assertThat(session.status()).isEqualTo(ExamSessionStatus.AWAITING_EVALUATION);
    }

    @Test
    @DisplayName("AC-12.03.1 the path score goes through the conversion table and the bands make the overall")
    void fullResult() {
        ExamSession session = passAll();
        List<Evaluation> evaluations = new ArrayList<>();
        for (SessionModule module : session.modules()) {
            for (ItemRef ref : module.plan().orElseThrow().refs()) {
                if (ref.taskType().closed()) {
                    continue;
                }
                double score = switch (ref.taskType()) {
                    case WRITE_EMAIL, LISTEN_AND_REPEAT -> 4;
                    default -> 3;
                };
                evaluations.add(new Evaluation(
                        PoolFixtures.uuid("submission " + ref.itemSetId()), ref.itemSetId(), ref.taskType(), score));
            }
        }

        ExamResult result = ExamScorer.score(session, ScoreConversionFixtures.v1(), evaluations);
        session.settle(!result.provisional(), T0.plusSeconds(3600));

        SectionResult reading = section(result, Section.READING);
        assertThat(reading.level()).isEqualTo(ModuleLevel.UPPER);
        assertThat(reading.rawScore()).isEqualTo(27.0);
        assertThat(reading.band()).isEqualTo(5.0);
        SectionResult listening = section(result, Section.LISTENING);
        assertThat(listening.level()).isEqualTo(ModuleLevel.LOWER);
        assertThat(listening.rawScore()).isEqualTo(22.0);
        assertThat(listening.band()).isEqualTo(3.5);
        SectionResult writing = section(result, Section.WRITING);
        assertThat(writing.rawScore()).isEqualTo(14.0);
        assertThat(writing.maxScore()).isEqualTo(20.0);
        assertThat(writing.band()).isEqualTo(4.5);
        SectionResult speaking = section(result, Section.SPEAKING);
        assertThat(speaking.rawScore()).isEqualTo(40.0);
        assertThat(speaking.maxScore()).isEqualTo(55.0);
        assertThat(speaking.band()).isEqualTo(4.5);
        assertThat(result.overall()).isEqualTo(4.5);
        assertThat(result.cefr()).isEqualTo("B2");
        assertThat(result.comparable0to120()).isEqualTo(84);
        assertThat(result.weakTaskTypes()).hasSizeLessThanOrEqualTo(3);
        assertThat(session.status()).isEqualTo(ExamSessionStatus.COMPLETED);
        assertThat(session.completedAt()).isEqualTo(T0.plusSeconds(3600));
    }

    /** Reading router 12/20 → UPPER, module 15/15; Listening router 10/23 → LOWER, module 12/12; Writing 7/10. */
    private static ExamSession passAll() {
        ExamSession session = start(ExamForms.mockExam(), 1.0);
        int[] correct = {12, 15, 10, 12, 7, 0};
        for (int i = 0; i < correct.length; i++) {
            SessionModule module = session.current().orElseThrow();
            session.submitModule(module.id(), results(module, correct[i]), submissions(module), false, null, T0, 1.0);
        }
        assertThat(session.allSubmitted()).isTrue();
        return session;
    }

    private static void passUntil(ExamSession session, Section section) {
        while (session.currentSection().orElseThrow() != section) {
            SessionModule module = session.current().orElseThrow();
            session.submitModule(module.id(), results(module, 1), submissions(module), false, null, T0, 1.0);
        }
    }

    private static List<Evaluation> evaluations(ExamSession session, double score) {
        return session.modules().stream()
                .flatMap(m -> m.plan().orElseThrow().refs().stream())
                .filter(ref -> !ref.taskType().closed())
                .map(ref -> new Evaluation(
                        PoolFixtures.uuid("submission " + ref.itemSetId()), ref.itemSetId(), ref.taskType(), score))
                .toList();
    }

    private static ExamSession start(ExamForm form, double timerScale) {
        AssembledForm assembled = FormAssembler.assemble(form, PoolFixtures.pool(), Map.of(), new Random(11));
        return ExamSession.start(
                PoolFixtures.uuid("session " + form.kind() + timerScale),
                USER,
                form,
                assembled,
                null,
                key("start"),
                T0,
                timerScale);
    }

    /** The first {@code correct} closed items of the module are right, the rest wrong. */
    private static List<ItemResult> results(SessionModule module, int correct) {
        List<ItemResult> results = new ArrayList<>();
        for (ItemRef ref : module.plan().orElseThrow().refs()) {
            if (!ref.taskType().closed()) {
                continue;
            }
            for (PoolItem item : ref.items()) {
                results.add(new ItemResult(item.itemId(), ref.taskType(), results.size() < correct, item.b()));
            }
        }
        return results;
    }

    private static List<UUID> submissions(SessionModule module) {
        return module.plan().orElseThrow().refs().stream()
                .filter(ref -> !ref.taskType().closed())
                .map(ref -> PoolFixtures.uuid("submission " + ref.itemSetId()))
                .toList();
    }

    private static SectionResult section(ExamResult result, Section section) {
        return result.sections().stream()
                .filter(s -> s.section() == section)
                .findFirst()
                .orElseThrow();
    }

    private static UUID key(String name) {
        return PoolFixtures.uuid("key " + name);
    }
}
