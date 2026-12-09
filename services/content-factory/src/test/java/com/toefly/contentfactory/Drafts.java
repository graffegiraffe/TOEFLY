package com.toefly.contentfactory;

import com.toefly.contentfactory.domain.task.TaskType;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.LinkedHashMap;
import java.util.Map;
import tools.jackson.databind.json.JsonMapper;

/** Recorded drafts of the generator ({@code fixtures/drafts/<TaskType>.json}); tests never call a model. */
public final class Drafts {

    public static final JsonMapper JSON = JsonMapper.builder().build();

    private Drafts() {}

    public static Map<String, Object> of(TaskType type) {
        return read("/fixtures/drafts/" + type.name() + ".json");
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> read(String path) {
        try (InputStream in = Drafts.class.getResourceAsStream(path)) {
            if (in == null) {
                throw new IllegalArgumentException("no fixture " + path);
            }
            return JSON.readValue(in, LinkedHashMap.class);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** A deep copy that tests may change. */
    public static Map<String, Object> copy(Map<String, Object> tree) {
        @SuppressWarnings("unchecked")
        Map<String, Object> copy = JSON.readValue(JSON.writeValueAsString(tree), LinkedHashMap.class);
        return copy;
    }
}
