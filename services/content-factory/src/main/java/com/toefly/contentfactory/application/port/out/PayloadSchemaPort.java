package com.toefly.contentfactory.application.port.out;

import com.toefly.contentfactory.domain.task.TaskType;
import java.util.List;
import java.util.Map;

/** The JSON Schema of a task type ({@code content/schemas/payload}, the one the seed import uses). */
public interface PayloadSchemaPort {

    /** Violations of the schema; empty when the payload is valid. */
    List<String> violations(TaskType type, Map<String, Object> payload);
}
