package com.toefly.mockexam.domain.session;

import com.toefly.common.web.ProblemProperties;
import com.toefly.common.web.ProblemType;
import java.util.Map;
import java.util.UUID;

/** The module is not part of the session. */
@ProblemType(value = "not-found", status = 404)
public class ModuleNotFoundException extends RuntimeException implements ProblemProperties {

    public ModuleNotFoundException(UUID moduleId) {
        super("Module " + moduleId + " is not part of this session.");
    }

    @Override
    public Map<String, Object> problemProperties() {
        return Map.of("resourceType", "ExamModule");
    }
}
