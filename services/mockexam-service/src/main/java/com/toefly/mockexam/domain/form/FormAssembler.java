package com.toefly.mockexam.domain.form;

import com.toefly.mockexam.domain.exam.ExamKind;
import com.toefly.mockexam.domain.exam.ModuleLevel;
import com.toefly.mockexam.domain.exam.TaskType;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.random.RandomGenerator;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;

/**
 * Assembles a form from the pool (docs/03 §9.2): unseen sets ranked by the distance of their mean {@code b} to the
 * target of the module, a random pick among the closest, distinct topics within a module. LOWER and UPPER are
 * assembled together with ROUTER. When unseen sets run out the oldest seen set is reused with {@code repeat = true}
 * (INV-EXM-04, docs/12 phase 7 decision 2); no generation is requested.
 */
public final class FormAssembler {

    /** Target mean {@code b} of the modules of a mock exam (§9.2). */
    static final Map<ModuleLevel, Double> TARGET =
            Map.of(ModuleLevel.ROUTER, 0.0, ModuleLevel.LOWER, -0.8, ModuleLevel.UPPER, 0.8);

    /** Diagnostic sets cover A2–C1 (AC-03.01.2): the slots of a section take these targets in turn. */
    static final double[] DIAGNOSTIC_TARGETS = {-0.5, 0.5, -1.5, 1.5};

    /** Rank window of the random pick: the {@code n + 4} closest (§9.2). */
    static final int WINDOW = 4;

    /** Deviation of a module mean from its target that is reported, not re-assembled (decision 2). */
    static final double DEVIATION_WARNING = 0.3;

    private FormAssembler() {}

    /**
     * @param seen sets the learner has seen, with the moment they were last seen
     */
    public static AssembledForm assemble(
            ExamForm form, List<PoolSet> pool, Map<UUID, Instant> seen, RandomGenerator random) {
        State state = new State(pool, seen, random);
        List<AssembledModule> modules = new ArrayList<>();
        for (FormModule module : form.modules()) {
            List<ItemRef> refs = new ArrayList<>();
            Set<String> topics = new HashSet<>();
            int index = 0;
            for (Slot slot : module.composition()) {
                if (slot.taskType().independentItems()) {
                    refs.addAll(state.pickItems(slot, target(form, module, index++), module, topics));
                } else {
                    for (int n = 0; n < slot.count(); n++) {
                        refs.add(state.pickSet(slot, target(form, module, index++), topics));
                    }
                }
            }
            AssembledModule assembled = new AssembledModule(module, refs);
            state.check(form, assembled);
            modules.add(assembled);
        }
        return new AssembledForm(modules, state.repeats, state.warnings);
    }

    static double target(ExamForm form, FormModule module, int slotIndex) {
        if (form.kind() == ExamKind.DIAGNOSTIC) {
            return DIAGNOSTIC_TARGETS[slotIndex % DIAGNOSTIC_TARGETS.length];
        }
        return module.level() == null ? 0.0 : TARGET.get(module.level());
    }

    private static final class State {
        private final List<PoolSet> pool;
        private final Map<UUID, Instant> seen;
        private final RandomGenerator random;
        private final Set<UUID> usedSets = new HashSet<>();
        private final Set<String> usedItems = new HashSet<>();
        private final List<UUID> repeats = new ArrayList<>();
        private final List<String> warnings = new ArrayList<>();

        State(List<PoolSet> pool, Map<UUID, Instant> seen, RandomGenerator random) {
            this.pool = pool;
            this.seen = seen;
            this.random = random;
        }

        ItemRef pickSet(Slot slot, double target, Set<String> topics) {
            List<PoolSet> fresh = ranked(
                    of(slot.taskType())
                            .filter(set -> !usedSets.contains(set.itemSetId()))
                            .filter(set -> !seen.containsKey(set.itemSetId())),
                    slot,
                    target);
            PoolSet chosen;
            boolean repeat;
            if (!fresh.isEmpty()) {
                chosen = pickRandom(fresh, topics);
                repeat = false;
            } else {
                chosen = oldestSeen(slot.taskType(), slot, target);
                repeat = true;
            }
            usedSets.add(chosen.itemSetId());
            topics.add(chosen.topic().toLowerCase(Locale.ROOT));
            List<PoolItem> sorted = chosen.items().stream()
                    .sorted(Comparator.comparingInt(PoolItem::ordinal))
                    .toList();
            List<PoolItem> items = sorted.stream()
                    .filter(item -> slot.ordinals().isEmpty() || slot.ordinals().contains(item.ordinal()))
                    .toList();
            if (items.size() < slot.ordinals().size()) {
                // No set has these ordinals (a seed set may start at 2): take as many of its first items instead.
                items = sorted.stream().limit(slot.ordinals().size()).toList();
            }
            List<Integer> ordinals = slot.ordinals().isEmpty()
                    ? List.of()
                    : items.stream().map(PoolItem::ordinal).toList();
            if (repeat) {
                repeats.add(chosen.itemSetId());
            }
            return ref(chosen, ordinals, items, repeat);
        }

        /** Independent items ({@code LISTEN_CHOOSE_RESPONSE}) gathered across sets, grouped back by set. */
        List<ItemRef> pickItems(Slot slot, double target, FormModule module, Set<String> topics) {
            List<PoolSet> order = new ArrayList<>(
                    ranked(of(slot.taskType()).filter(set -> !seen.containsKey(set.itemSetId())), slot, target));
            of(slot.taskType())
                    .filter(set -> seen.containsKey(set.itemSetId()))
                    .sorted(Comparator.comparing((PoolSet set) -> seen.get(set.itemSetId())))
                    .forEach(order::add);
            Map<PoolSet, List<PoolItem>> picked = new LinkedHashMap<>();
            int needed = slot.count();
            for (PoolSet set : order) {
                for (PoolItem item : set.items().stream()
                        .sorted(Comparator.comparingInt(PoolItem::ordinal))
                        .toList()) {
                    if (needed == 0) {
                        break;
                    }
                    if (usedItems.add(set.itemSetId() + "#" + item.ordinal())) {
                        picked.computeIfAbsent(set, key -> new ArrayList<>()).add(item);
                        needed--;
                    }
                }
            }
            if (picked.isEmpty()) {
                throw new ExamPoolExhaustedException(slot.taskType());
            }
            if (needed > 0) {
                warnings.add(module.section() + " " + levelName(module) + ": " + (slot.count() - needed) + " of "
                        + slot.count() + " " + slot.taskType() + " items available");
            }
            List<ItemRef> refs = new ArrayList<>();
            picked.forEach((set, items) -> {
                boolean repeat = seen.containsKey(set.itemSetId());
                if (repeat && !repeats.contains(set.itemSetId())) {
                    repeats.add(set.itemSetId());
                }
                usedSets.add(set.itemSetId());
                topics.add(set.topic().toLowerCase(Locale.ROOT));
                refs.add(ref(set, items.stream().map(PoolItem::ordinal).toList(), items, repeat));
            });
            return refs;
        }

        void check(ExamForm form, AssembledModule module) {
            FormModule definition = module.definition();
            if (module.itemCount() != definition.itemCount()) {
                warnings.add(definition.section() + " " + levelName(definition) + ": " + module.itemCount()
                        + " items instead of " + definition.itemCount());
            }
            if (form.kind() == ExamKind.MOCK_EXAM && definition.level() != null) {
                double mean = module.refs().stream()
                        .flatMap(ref -> ref.items().stream())
                        .mapToDouble(item -> item.b() == null ? 0.0 : item.b())
                        .average()
                        .orElse(0.0);
                double target = TARGET.get(definition.level());
                if (Math.abs(mean - target) > DEVIATION_WARNING) {
                    warnings.add(String.format(
                            Locale.ROOT,
                            "%s %s: mean b %.2f deviates from the target %.1f",
                            definition.section(),
                            definition.level(),
                            mean,
                            target));
                }
            }
        }

        private Stream<PoolSet> of(TaskType type) {
            return pool.stream().filter(set -> set.taskType() == type);
        }

        private PoolSet oldestSeen(TaskType type, Slot slot, double target) {
            return of(type).filter(set -> !usedSets.contains(set.itemSetId()))
                    .filter(set -> seen.containsKey(set.itemSetId()))
                    .min(Comparator.comparing((PoolSet set) -> seen.get(set.itemSetId())))
                    .or(() -> ranked(of(type), slot, target).stream().findFirst())
                    .orElseThrow(() -> new ExamPoolExhaustedException(type));
        }

        private static List<PoolSet> ranked(Stream<PoolSet> sets, Slot slot, double target) {
            return sets.sorted(Comparator.comparingInt((PoolSet set) -> fits(set, slot) ? 0 : 1)
                            .thenComparingDouble(set -> Math.abs(set.bMean() - target))
                            .thenComparing(PoolSet::itemSetId))
                    .toList();
        }

        /** The set has the size the slot asks for and every ordinal of a subset slot. */
        private static boolean fits(PoolSet set, Slot slot) {
            Integer size = slot.setSize();
            if (size != null && set.itemCount() != size) {
                return false;
            }
            Set<Integer> ordinals = new HashSet<>();
            set.items().forEach(item -> ordinals.add(item.ordinal()));
            return ordinals.containsAll(slot.ordinals());
        }

        private PoolSet pickRandom(List<PoolSet> ranked, Set<String> topics) {
            List<PoolSet> window = ranked.subList(0, Math.min(ranked.size(), 1 + WINDOW));
            List<PoolSet> distinct = window.stream()
                    .filter(set -> !topics.contains(set.topic().toLowerCase(Locale.ROOT)))
                    .toList();
            List<PoolSet> choice = distinct.isEmpty() ? window : distinct;
            return choice.get(random.nextInt(choice.size()));
        }

        private static ItemRef ref(PoolSet set, List<Integer> ordinals, List<PoolItem> items, boolean repeat) {
            double bMean = items.stream()
                    .map(PoolItem::b)
                    .filter(b -> b != null)
                    .mapToDouble(Double::doubleValue)
                    .average()
                    .orElse(set.bMean());
            int total = Math.max(
                    1, set.items().isEmpty() ? set.itemCount() : set.items().size());
            double audio = set.taskType().independentItems()
                    ? set.taskType().audioSeconds(set.estimatedMinutes(), items.size())
                    : set.taskType().audioSeconds(set.estimatedMinutes(), total);
            return new ItemRef(set.itemSetId(), set.version(), set.taskType(), ordinals, items, bMean, audio, repeat);
        }

        private static String levelName(FormModule module) {
            @Nullable ModuleLevel level = module.level();
            return level == null ? "LINEAR" : level.name();
        }
    }
}
