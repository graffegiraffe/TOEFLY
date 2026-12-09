package com.toefly.contentfactory.application.port.out;

import com.toefly.contentfactory.domain.rules.TaskProfile;
import com.toefly.contentfactory.domain.task.TaskType;

/** Feature profiles of the EXTRACTED sets ({@code content/profiles}, docs/08 §8.2). */
public interface TaskProfilePort {

    TaskProfile profile(TaskType type);
}
