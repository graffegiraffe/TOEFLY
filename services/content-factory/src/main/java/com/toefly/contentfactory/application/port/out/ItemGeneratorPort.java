package com.toefly.contentfactory.application.port.out;

import com.toefly.contentfactory.domain.task.Cefr;
import com.toefly.contentfactory.domain.task.TaskType;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/** {@code ItemGenerator}: prompt {@code factory.generate.<TaskType>}, use case {@code ITEM_GENERATION}. */
public interface ItemGeneratorPort {

    /**
     * One call of the generator.
     *
     * @param examples few-shot payloads of real sets
     * @param feedback violations of the previous attempt, if any
     */
    record Call(
            TaskType taskType,
            Cefr targetCefr,
            double targetDifficulty,
            @Nullable String topicArea,
            List<String> skillFocus,
            List<Map<String, Object>> examples,
            List<String> avoidTopics,
            long seed,
            @Nullable String feedback) {

        public Call {
            skillFocus = List.copyOf(skillFocus);
            examples = List.copyOf(examples);
            avoidTopics = List.copyOf(avoidTopics);
        }
    }

    /**
     * The draft and its AI stamp.
     *
     * @param integrityFlags flags of the output guard ({@code UNSAFE_CONTENT}, {@code GUARD_UNAVAILABLE})
     */
    record Generated(
            Map<String, Object> draft,
            String model,
            String promptVersion,
            String aiCallId,
            List<String> integrityFlags) {

        public Generated {
            integrityFlags = List.copyOf(integrityFlags);
        }
    }

    Generated generate(Call call);
}
