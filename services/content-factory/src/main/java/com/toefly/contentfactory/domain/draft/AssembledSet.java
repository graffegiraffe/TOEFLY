package com.toefly.contentfactory.domain.draft;

import com.toefly.contentfactory.domain.task.TaskType;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * A payload built from a draft, with what the later stages need: the items with their subskills, the text of the
 * stimulus (metrics and duplicates) and the accent of the TTS refs.
 *
 * @param stimulusText the text a learner reads or hears before the questions
 */
public record AssembledSet(
        TaskType taskType,
        String topic,
        @Nullable String domain,
        List<String> skills,
        Map<String, Object> payload,
        List<ItemMeta> items,
        String stimulusText,
        @Nullable Accent accent) {

    public AssembledSet {
        skills = List.copyOf(skills);
        items = List.copyOf(items);
    }

    /**
     * One item of the set.
     *
     * @param scored whether the item is scored against a key (closed items get a Rasch difficulty)
     */
    public record ItemMeta(int ordinal, @Nullable String subskill, boolean scored) {}
}
