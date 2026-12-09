package com.toefly.contentfactory.domain.rules;

import com.toefly.contentfactory.domain.task.TaskType;
import java.util.Map;
import java.util.Optional;

/**
 * Feature profile of a task type built from its EXTRACTED sets ({@code content/profiles/<TaskType>.json}).
 *
 * @param sets number of sets the profile is built from
 * @param unverified the bounds are the configured ETS defaults, not data ({@code n < 3}, docs/08 §8.2)
 * @param version build date of the profile, written to the generation block
 */
public record TaskProfile(
        TaskType taskType, int sets, boolean unverified, String version, Map<String, FeatureStats> features) {

    public TaskProfile {
        features = Map.copyOf(features);
    }

    public Optional<FeatureStats> feature(String name) {
        return Optional.ofNullable(features.get(name));
    }

    /** A profile without features: every check against it is skipped. */
    public static TaskProfile empty(TaskType type) {
        return new TaskProfile(type, 0, true, "none", Map.of());
    }
}
