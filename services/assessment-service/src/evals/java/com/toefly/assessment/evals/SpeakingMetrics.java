package com.toefly.assessment.evals;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Metrics and thresholds of docs/06-ai-agent.md §7.3 for the Speaking suites. */
public final class SpeakingMetrics {

    public static final Map<String, double[]> REPEAT_THRESHOLDS = new LinkedHashMap<>();
    public static final Map<String, double[]> INTERVIEW_THRESHOLDS = new LinkedHashMap<>();

    static {
        // docs/06 §7.3: speaking-repeat gates ±0.5 and TTS floor; monotonicity from synthetic distortions.
        REPEAT_THRESHOLDS.put("within05", new double[] {0.80, Double.NaN});
        REPEAT_THRESHOLDS.put("ttsFloor", new double[] {1.0, Double.NaN});
        REPEAT_THRESHOLDS.put("monotonicity", new double[] {0.95, Double.NaN});
        // docs/06 §7.3: speaking-interview gates QWK; keep agreement / bias / monotonicity as in Writing.
        INTERVIEW_THRESHOLDS.put("within05", new double[] {0.80, Double.NaN});
        INTERVIEW_THRESHOLDS.put("within10", new double[] {0.95, Double.NaN});
        INTERVIEW_THRESHOLDS.put("qwk", new double[] {0.60, Double.NaN});
        INTERVIEW_THRESHOLDS.put("absBias", new double[] {Double.NaN, 0.30});
        INTERVIEW_THRESHOLDS.put("monotonicity", new double[] {0.95, Double.NaN});
    }

    static final int MIN_GOLD_CASES = 10;

    private SpeakingMetrics() {}

    public static Map<String, double[]> thresholds(String suite) {
        return suite.startsWith("speaking-interview") ? INTERVIEW_THRESHOLDS : REPEAT_THRESHOLDS;
    }

    public static Map<String, Double> compute(String suite, List<CaseResult> results) {
        List<CaseResult> gold = results.stream().filter(r -> r.gold() != null).toList();
        Map<String, Double> m = new LinkedHashMap<>();
        m.put("cases", (double) results.size());
        m.put("goldCases", (double) gold.size());
        m.put("within05", share(gold, r -> Math.abs(r.predicted() - r.gold()) <= 0.5));
        m.put("within10", share(gold, r -> Math.abs(r.predicted() - r.gold()) <= 1.0));
        m.put("mae", gold.stream().mapToDouble(r -> Math.abs(r.predicted() - r.gold())).average().orElse(0));
        double bias = gold.stream().mapToDouble(r -> r.predicted() - r.gold()).average().orElse(0);
        m.put("bias", bias);
        m.put("absBias", Math.abs(bias));
        m.put(
                "qwk",
                Metrics.qwk(
                        gold.stream().map(r -> Metrics.round(r.gold())).toList(),
                        gold.stream().map(r -> Metrics.round(r.predicted())).toList()));
        Map<String, CaseResult> byId =
                results.stream().collect(Collectors.toMap(CaseResult::caseId, Function.identity()));
        List<CaseResult> distorted = results.stream().filter(r -> r.distortionOf() != null).toList();
        m.put("monotonicity", share(distorted, r -> {
            CaseResult original = byId.get(r.distortionOf());
            return original == null || r.predicted() <= original.predicted();
        }));
        if (suite.startsWith("speaking-repeat")) {
            List<CaseResult> tts = gold.stream()
                    .filter(r -> r.caseId().contains("-tts") || r.caseId().contains("-exact"))
                    .filter(r -> r.distortionOf() == null)
                    .toList();
            m.put("ttsFloor", share(tts, r -> r.predicted() >= 4.5));
        }
        return m;
    }

    public static List<String> failures(String suite, Map<String, Double> metrics) {
        List<String> failed = new ArrayList<>();
        if (metrics.getOrDefault("goldCases", 0.0) < MIN_GOLD_CASES) {
            failed.add("goldCases");
        }
        thresholds(suite).entrySet().stream()
                .filter(t -> {
                    Double value = metrics.get(t.getKey());
                    double min = t.getValue()[0];
                    double max = t.getValue()[1];
                    return value == null
                            || (!Double.isNaN(min) && value < min)
                            || (!Double.isNaN(max) && value > max);
                })
                .map(Map.Entry::getKey)
                .forEach(failed::add);
        return failed;
    }

    public static boolean passed(String suite, Map<String, Double> metrics) {
        return failures(suite, metrics).isEmpty();
    }

    static String markdown(String suite, Map<String, Double> metrics) {
        StringBuilder out = new StringBuilder("| Metric (" + suite + ") | Value | Threshold |\n|---|---|---|\n");
        Map<String, double[]> bounds = thresholds(suite);
        metrics.forEach((name, value) -> {
            double[] t = bounds.get(name);
            String bound = t == null ? "" : !Double.isNaN(t[0]) ? "≥ " + t[0] : "≤ " + t[1];
            out.append("| ")
                    .append(name)
                    .append(" | ")
                    .append(String.format(java.util.Locale.ROOT, "%.3f", value))
                    .append(" | ")
                    .append(bound)
                    .append(" |\n");
        });
        return out.toString();
    }

    static boolean same(Map<String, Double> a, Map<String, Double> b) {
        return a.keySet().stream()
                .allMatch(key -> b.containsKey(key)
                        && Math.abs(Objects.requireNonNull(a.get(key)) - Objects.requireNonNull(b.get(key)))
                                < 1e-9);
    }

    private static double share(List<CaseResult> results, java.util.function.Predicate<CaseResult> ok) {
        if (results.isEmpty()) {
            return 1.0;
        }
        return (double) results.stream().filter(ok).count() / results.size();
    }
}
