package com.toefly.contentfactory.adapter.out.profile;

import com.toefly.contentfactory.application.port.out.TaskProfilePort;
import com.toefly.contentfactory.domain.rules.FeatureStats;
import com.toefly.contentfactory.domain.rules.TaskProfile;
import com.toefly.contentfactory.domain.task.TaskType;
import java.io.IOException;
import java.io.InputStream;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Profiles from {@code classpath:profiles/<TaskType>.json} (copied from {@code content/profiles} at build time). A
 * missing profile gives an empty one: rules without bounds still run, the set is then never auto-approved because
 * its z-scores are unknown.
 */
public class ClasspathProfileAdapter implements TaskProfilePort {

    private static final Logger log = LoggerFactory.getLogger(ClasspathProfileAdapter.class);
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final Map<TaskType, TaskProfile> profiles = new EnumMap<>(TaskType.class);

    public ClasspathProfileAdapter() {
        for (TaskType type : TaskType.values()) {
            profiles.put(type, load(type));
        }
    }

    @Override
    public TaskProfile profile(TaskType type) {
        return profiles.get(type);
    }

    static TaskProfile load(TaskType type) {
        String path = "/profiles/" + type.name() + ".json";
        try (InputStream in = ClasspathProfileAdapter.class.getResourceAsStream(path)) {
            if (in == null) {
                log.warn("No profile {}; rules run without profile bounds", path);
                return TaskProfile.empty(type);
            }
            return parse(type, JSON.readTree(in));
        } catch (IOException | RuntimeException broken) {
            log.warn("Profile {} is unreadable: {}", path, broken.getMessage());
            return TaskProfile.empty(type);
        }
    }

    static TaskProfile parse(TaskType type, JsonNode node) {
        Map<String, FeatureStats> features = new LinkedHashMap<>();
        node.path("features").properties().forEach(entry -> {
            JsonNode f = entry.getValue();
            features.put(
                    entry.getKey(),
                    new FeatureStats(
                            f.path("n").asInt(),
                            f.path("min").asDouble(),
                            f.path("max").asDouble(),
                            f.path("p5").asDouble(),
                            f.path("p50").asDouble(),
                            f.path("p95").asDouble(),
                            f.path("mean").asDouble(),
                            f.path("sd").asDouble()));
        });
        return new TaskProfile(
                type,
                node.path("sets").asInt(),
                node.path("unverified").asBoolean(true),
                node.path("version").asString("unknown"),
                features);
    }
}
