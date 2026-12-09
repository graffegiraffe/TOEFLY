package com.toefly.contentfactory.application.port.out;

import com.toefly.contentfactory.domain.similarity.Similarity;
import com.toefly.contentfactory.domain.task.TaskType;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** content-service: few-shot examples and the duplicate check (docs/05 §9.3.1). */
public interface ContentCatalogPort {

    record Example(UUID itemSetId, String topic, Map<String, Object> payload) {}

    List<Example> examples(TaskType type, double targetB, @Nullable String topic, int limit);

    Similarity similarity(TaskType type, String text);
}
