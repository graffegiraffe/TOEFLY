package com.toefly.mockexam.domain.form;

import com.toefly.common.web.ProblemProperties;
import com.toefly.common.web.ProblemType;
import com.toefly.mockexam.domain.exam.TaskType;
import java.util.Map;

/** The bank has no set of the type, not even one to repeat (docs/05 §6.9). */
@ProblemType(value = "exam-pool-exhausted", status = 422)
public class ExamPoolExhaustedException extends RuntimeException implements ProblemProperties {

    private final TaskType taskType;

    public ExamPoolExhaustedException(TaskType taskType) {
        super("The bank has no approved " + taskType + " set for the exam.");
        this.taskType = taskType;
    }

    @Override
    public Map<String, Object> problemProperties() {
        return Map.of("taskType", taskType.name());
    }
}
