package com.toefly.contentfactory.domain.rules;

import java.util.List;
import java.util.Map;

/** Result of {@code RULE_CHECK}: violations, the measured features and their z-scores against the profile. */
public record RuleReport(List<Violation> violations, Map<String, Double> features, Map<String, Double> z) {

    public RuleReport {
        violations = List.copyOf(violations);
        features = Map.copyOf(features);
        z = Map.copyOf(z);
    }

    public boolean passed() {
        return violations.stream().noneMatch(Violation::failing);
    }

    public long warnings() {
        return violations.stream().filter(v -> !v.failing()).count();
    }

    public List<Violation> failures() {
        return violations.stream().filter(Violation::failing).toList();
    }

    public double maxAbsZ() {
        return z.values().stream().mapToDouble(Math::abs).max().orElse(0);
    }
}
