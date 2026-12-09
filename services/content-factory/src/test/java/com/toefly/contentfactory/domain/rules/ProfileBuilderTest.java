package com.toefly.contentfactory.domain.rules;

import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.toefly.contentfactory.domain.task.TaskType;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * Builds {@code content/profiles/<TaskType>.json} (docs/08 §8.2) from the EXTRACTED {@code TOEFL_2026} sets of the
 * local seed with the same {@link Features} the validator uses (docs/12, stage 9, decision 3). Only numbers are
 * written. Runs on the author's machine: {@code ./mvnw -pl services/content-factory test -Dtest=ProfileBuilderTest
 * -Dtoefly.profiles.seed=content/seed}; without the property it is skipped (CI has no seed).
 */
class ProfileBuilderTest {

    static final JsonMapper JSON =
            JsonMapper.builder().enable(SerializationFeature.INDENT_OUTPUT).build();

    /**
     * ETS defaults for task types with fewer than 3 real sets: {@code feature → [min, max]}, marked unverified
     * (docs/08 §8.2). Lengths follow docs/03 §4 and the canon of docs/00 §5.1.
     */
    static final Map<TaskType, Map<String, double[]>> ETS_DEFAULTS = Map.of(
            TaskType.BUILD_A_SENTENCE,
                    Map.of(
                            Features.SENTENCE_WORDS, new double[] {6, 16},
                            Features.CHUNKS, new double[] {5, 8},
                            Features.ITEM_COUNT, new double[] {9, 10}),
            TaskType.WRITE_EMAIL,
                    Map.of(
                            Features.WORD_COUNT, new double[] {50, 110},
                            Features.MODEL_ANSWER_WORDS, new double[] {100, 200}),
            TaskType.WRITE_ACADEMIC_DISCUSSION,
                    Map.of(
                            Features.WORD_COUNT, new double[] {110, 220},
                            Features.MODEL_ANSWER_WORDS, new double[] {110, 220}),
            TaskType.TAKE_AN_INTERVIEW,
                    Map.of(
                            Features.QUESTION_WORDS, new double[] {10, 40},
                            Features.ITEM_COUNT, new double[] {4, 4}));

    @Test
    void buildProfiles() throws IOException {
        String seed = System.getProperty("toefly.profiles.seed", "");
        assumeTrue(!seed.isBlank() && Files.isDirectory(Path.of(seed)), "no seed directory given");
        Path out = Path.of(System.getProperty("toefly.profiles.out", "../../content/profiles"));
        Map<TaskType, List<Map<String, Double>>> measured = new EnumMap<>(TaskType.class);
        try (Stream<Path> files = Files.walk(Path.of(seed))) {
            for (Path file : files.filter(p -> p.toString().endsWith(".json")
                            && p.getParent().getFileName().toString().equals("item-sets"))
                    .sorted()
                    .toList()) {
                @SuppressWarnings("unchecked")
                Map<String, Object> envelope = JSON.readValue(file.toFile(), Map.class);
                @SuppressWarnings("unchecked")
                Map<String, Object> set = (Map<String, Object>) envelope.get("itemSet");
                if (set == null
                        || !"EXTRACTED".equals(set.get("provenance"))
                        || !"TOEFL_2026".equals(set.get("examFormat"))) {
                    continue;
                }
                var type = TaskType.parse(String.valueOf(set.get("taskType")));
                if (type.isEmpty()) {
                    continue;
                }
                @SuppressWarnings("unchecked")
                Map<String, Object> payload = (Map<String, Object>) set.get("payload");
                measured.computeIfAbsent(type.get(), t -> new ArrayList<>()).add(Features.of(type.get(), payload));
            }
        }
        Files.createDirectories(out);
        for (TaskType type : TaskType.values()) {
            List<Map<String, Double>> rows = measured.getOrDefault(type, List.of());
            Map<String, Object> features = new TreeMap<>();
            boolean unverified = rows.size() < 3;
            if (!rows.isEmpty()) {
                for (String feature : rows.getFirst().keySet()) {
                    features.put(
                            feature,
                            stats(rows.stream().map(r -> r.get(feature)).toList()));
                }
            }
            if (unverified) {
                ETS_DEFAULTS
                        .getOrDefault(type, Map.of())
                        .forEach((feature, range) -> features.put(feature, defaults(range)));
            }
            Map<String, Object> profile = new LinkedHashMap<>();
            profile.put("taskType", type.name());
            profile.put("sets", rows.size());
            profile.put("unverified", unverified);
            profile.put("version", LocalDate.now().toString());
            profile.put("source", "EXTRACTED TOEFL_2026 sets of the seed; numbers only");
            profile.put("features", features);
            Files.writeString(out.resolve(type.name() + ".json"), JSON.writeValueAsString(profile) + "\n");
        }
    }

    static Map<String, Object> stats(List<Double> values) {
        List<Double> sorted = values.stream().sorted().toList();
        double mean = values.stream().mapToDouble(Double::doubleValue).average().orElse(0);
        double variance = values.size() < 2
                ? 0
                : values.stream().mapToDouble(v -> (v - mean) * (v - mean)).sum() / (values.size() - 1);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("n", values.size());
        out.put("min", round(sorted.getFirst()));
        out.put("max", round(sorted.getLast()));
        out.put("p5", round(percentile(sorted, 0.05)));
        out.put("p50", round(percentile(sorted, 0.50)));
        out.put("p95", round(percentile(sorted, 0.95)));
        out.put("mean", round(mean));
        out.put("sd", round(Math.sqrt(variance)));
        return out;
    }

    static Map<String, Object> defaults(double[] range) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("n", 0);
        out.put("min", range[0]);
        out.put("max", range[1]);
        out.put("p5", range[0]);
        out.put("p50", (range[0] + range[1]) / 2);
        out.put("p95", range[1]);
        out.put("mean", (range[0] + range[1]) / 2);
        out.put("sd", round((range[1] - range[0]) / 4));
        return out;
    }

    static double percentile(List<Double> sorted, double q) {
        double position = q * (sorted.size() - 1);
        int low = (int) Math.floor(position);
        int high = (int) Math.ceil(position);
        return sorted.get(low) + (sorted.get(high) - sorted.get(low)) * (position - low);
    }

    static double round(double value) {
        return Math.round(value * 100) / 100.0;
    }
}
