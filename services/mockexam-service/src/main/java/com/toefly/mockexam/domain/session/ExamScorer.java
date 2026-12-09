package com.toefly.mockexam.domain.session;

import com.toefly.mockexam.domain.exam.ExamKind;
import com.toefly.mockexam.domain.exam.ModuleLevel;
import com.toefly.mockexam.domain.exam.ModuleStage;
import com.toefly.mockexam.domain.exam.Section;
import com.toefly.mockexam.domain.exam.TaskType;
import com.toefly.mockexam.domain.form.ItemRef;
import com.toefly.mockexam.domain.scoring.AbilityEstimator;
import com.toefly.mockexam.domain.scoring.BandScale;
import com.toefly.mockexam.domain.scoring.Bands;
import com.toefly.mockexam.domain.scoring.RubricScale;
import com.toefly.mockexam.domain.scoring.ScoreConversion;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Scores a session whose modules are all submitted (docs/03 §9.4, §8.3–8.5).
 *
 * <ul>
 *   <li>Reading, Listening of a mock exam: raw path score (router + module, out of 35) through
 *       {@code score_conversion_table}; the LOWER path is capped at 5.0. The diagnostic is linear: MAP θ of its items
 *       (§7.3) through {@code band-scale-v1} (§8.1).
 *   <li>Writing: {@code 10·p_bas + Σ production scores} over its maximum, through the rubric share table (§8.3).
 *   <li>Speaking: production scores weighted by their item counts ({@code 7·LR + 4·INT}, max 55, §8.4).
 *   <li>Overall: mean of the four bands rounded to 0.5; {@code null} while a section is pending or skipped.
 * </ul>
 */
public final class ExamScorer {

    /** Share of points below which a task type is reported as weak in {@code exam-completed}. */
    static final double WEAK_SHARE = 0.7;

    static final int MAX_WEAK = 3;

    private ExamScorer() {}

    public static ExamResult score(ExamSession session, ScoreConversion conversion, List<Evaluation> evaluations) {
        if (!session.allSubmitted()) {
            throw new IllegalStateException("The session still has modules to pass");
        }
        Set<UUID> evaluated = new HashSet<>();
        evaluations.forEach(e -> evaluated.add(e.submissionId()));
        List<SectionResult> sections = new ArrayList<>();
        Map<TaskType, double[]> shares = new EnumMap<>(TaskType.class);
        for (Section section : Section.values()) {
            List<SessionModule> modules = session.modules().stream()
                    .filter(m -> m.section() == section)
                    .toList();
            if (modules.isEmpty()) {
                continue;
            }
            for (SessionModule module : modules) {
                for (ItemResult item : module.results()) {
                    add(shares, item.taskType(), item.correct() ? 1 : 0, 1);
                }
            }
            long seconds = modules.stream()
                    .filter(m -> m.startedAt() != null && m.submittedAt() != null)
                    .mapToLong(m -> Math.max(
                            0, Duration.between(m.startedAt(), m.submittedAt()).toSeconds()))
                    .sum();
            sections.add(
                    switch (section) {
                        case READING, LISTENING -> closedSection(session, section, modules, conversion, seconds);
                        case WRITING, SPEAKING ->
                            productionSection(session, section, modules, evaluations, evaluated, shares, seconds);
                    });
        }
        boolean complete = sections.stream().allMatch(s -> s.status() == SectionStatus.SCORED);
        Double overall = complete
                ? Bands.overall(sections.stream()
                        .map(SectionResult::band)
                        .map(b -> b == null ? 1.0 : b)
                        .toList())
                : null;
        return new ExamResult(session.id(), session.userId(), session.kind(), sections, overall, weak(shares));
    }

    private static SectionResult closedSection(
            ExamSession session,
            Section section,
            List<SessionModule> modules,
            ScoreConversion conversion,
            long seconds) {
        int raw = modules.stream().mapToInt(SessionModule::correct).sum();
        int max = modules.stream().mapToInt(SessionModule::scoredItems).sum();
        double theta = AbilityEstimator.theta(modules.stream()
                .flatMap(m -> m.results().stream())
                .map(item -> new AbilityEstimator.Response(item.b() == null ? 0.0 : item.b(), item.correct() ? 1 : 0))
                .toList());
        @Nullable
        ModuleLevel level = modules.stream()
                .filter(m -> m.stage() == ModuleStage.ADAPTIVE)
                .map(SessionModule::level)
                .filter(l -> l != null)
                .findFirst()
                .orElse(null);
        double band;
        if (session.kind() == ExamKind.MOCK_EXAM && level != null) {
            band = conversion.band(section, level, ScoreConversion.scaled(raw, max), session.lowerPathMaxBand());
        } else {
            band = BandScale.band(theta);
        }
        return new SectionResult(
                section, SectionStatus.SCORED, band, (double) raw, (double) max, level, theta, seconds);
    }

    private static SectionResult productionSection(
            ExamSession session,
            Section section,
            List<SessionModule> modules,
            List<Evaluation> evaluations,
            Set<UUID> evaluated,
            Map<TaskType, double[]> shares,
            long seconds) {
        if (section == Section.SPEAKING && session.speakingSkipped()) {
            return new SectionResult(section, SectionStatus.SKIPPED, null, null, null, null, null, seconds);
        }
        boolean waiting =
                modules.stream().flatMap(m -> m.submissionIds().stream()).anyMatch(id -> !evaluated.contains(id));
        double raw = 0;
        double max = 0;
        boolean pending = false;
        int closedTotal = modules.stream().mapToInt(SessionModule::scoredItems).sum();
        if (closedTotal > 0) {
            int closedCorrect =
                    modules.stream().mapToInt(SessionModule::correct).sum();
            raw += 10.0 * closedCorrect / closedTotal;
            max += 10;
        }
        for (SessionModule module : modules) {
            for (ItemRef ref : module.plan().map(ModulePlan::refs).orElse(List.of())) {
                if (ref.taskType().closed()) {
                    continue;
                }
                double weight = section == Section.SPEAKING ? Math.max(1, ref.itemCount()) : 1;
                Optional<Evaluation> evaluation = evaluations.stream()
                        .filter(e -> e.itemSetId().equals(ref.itemSetId()) && e.taskType() == ref.taskType())
                        .findFirst();
                if (evaluation.isPresent()) {
                    raw += weight * evaluation.get().score();
                    add(shares, ref.taskType(), evaluation.get().score() / 5, 1);
                } else if (waiting) {
                    pending = true;
                } else {
                    add(shares, ref.taskType(), 0, 1);
                }
                max += weight * 5;
            }
        }
        if (pending) {
            return new SectionResult(section, SectionStatus.PENDING, null, null, null, null, null, seconds);
        }
        double band = max == 0 ? 1.0 : RubricScale.band(raw / max);
        return new SectionResult(section, SectionStatus.SCORED, band, round(raw), max, null, null, seconds);
    }

    private static void add(Map<TaskType, double[]> shares, TaskType type, double points, double max) {
        double[] total = shares.computeIfAbsent(type, key -> new double[2]);
        total[0] += points;
        total[1] += max;
    }

    private static List<TaskType> weak(Map<TaskType, double[]> shares) {
        return shares.entrySet().stream()
                .filter(e -> e.getValue()[1] > 0 && e.getValue()[0] / e.getValue()[1] < WEAK_SHARE)
                .sorted(Comparator.comparingDouble(
                                (Map.Entry<TaskType, double[]> e) -> e.getValue()[0] / e.getValue()[1])
                        .thenComparing(Map.Entry::getKey))
                .limit(MAX_WEAK)
                .map(Map.Entry::getKey)
                .toList();
    }

    private static double round(double value) {
        return Math.round(value * 100) / 100.0;
    }
}
