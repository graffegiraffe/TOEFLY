package com.toefly.contentfactory.evals;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.JsonNode;

/**
 * Metrics of the {@code item-generation} evals (docs/08 §11, docs/12 stage 9, decision 18), computed from the cases of a
 * report, one case a slot: the share that passed every check at the first attempt, the share published within three
 * attempts, and the share of solved items where the blind solver agreed with the key.
 */
final class ItemGenerationMetrics {

    static final Map<String, Double> THRESHOLDS = Map.of(
            "firstPassRate", 0.80,
            "finalPassRate", 0.95,
            "solverAgreementRate", 0.95);

    private ItemGenerationMetrics() {}

    static Map<String, Double> of(List<JsonNode> cases) {
        int slots = cases.size();
        int first = 0;
        int published = 0;
        int solved = 0;
        int agreed = 0;
        for (JsonNode c : cases) {
            JsonNode attempts = c.path("attempts");
            if (!attempts.isEmpty() && !"FAIL".equals(attempts.get(0).path("verdict").asString(""))) {
                first++;
            }
            if (c.path("published").asBoolean(false)) {
                published++;
            }
            for (JsonNode attempt : attempts) {
                for (JsonNode item : attempt.path("solver")) {
                    solved++;
                    if (item.path("agreed").asBoolean(false)) {
                        agreed++;
                    }
                }
            }
        }
        Map<String, Double> metrics = new LinkedHashMap<>();
        metrics.put("slots", (double) slots);
        metrics.put("firstPassRate", share(first, slots));
        metrics.put("finalPassRate", share(published, slots));
        metrics.put("solverItems", (double) solved);
        metrics.put("solverAgreementRate", share(agreed, solved));
        return metrics;
    }

    static List<String> misses(Map<String, Double> metrics) {
        List<String> misses = new ArrayList<>();
        THRESHOLDS.forEach((name, threshold) -> {
            Double value = metrics.get(name);
            if (value == null || value < threshold) {
                misses.add(name + " " + value + " < " + threshold);
            }
        });
        return misses.stream().sorted().toList();
    }

    private static double share(int part, int whole) {
        return whole == 0 ? 0.0 : Math.round(1000.0 * part / whole) / 1000.0;
    }
}
