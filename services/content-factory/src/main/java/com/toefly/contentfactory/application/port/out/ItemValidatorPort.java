package com.toefly.contentfactory.application.port.out;

import com.toefly.contentfactory.domain.policy.ValidatorVerdict;
import com.toefly.contentfactory.domain.task.TaskType;
import java.util.List;
import java.util.Map;

/** LLM part of {@code ItemValidator}: prompt {@code factory.validate}, use case {@code ITEM_VALIDATION}. */
public interface ItemValidatorPort {

    /** An issue: {@code type} of 06 §5.8, where and what. */
    record Issue(String type, String where, String detail) {}

    record Validated(ValidatorVerdict verdict, List<Issue> issues, String model) {

        public Validated {
            issues = List.copyOf(issues);
        }
    }

    Validated validate(TaskType type, Map<String, Object> payload, String generatorModel);
}
