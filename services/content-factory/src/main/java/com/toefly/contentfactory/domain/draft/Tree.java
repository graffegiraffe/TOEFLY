package com.toefly.contentfactory.domain.draft;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * Reading helpers for JSON trees kept as plain maps and lists: the domain gets the generator draft and builds the
 * payload without a JSON library (the adapters convert).
 */
public final class Tree {

    private Tree() {}

    public static String text(@Nullable Map<String, Object> map, String key) {
        if (map == null) {
            return "";
        }
        Object value = map.get(key);
        return value == null ? "" : String.valueOf(value).strip();
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> map(@Nullable Object value) {
        return value instanceof Map<?, ?> map ? (Map<String, Object>) map : Map.of();
    }

    public static Map<String, Object> map(@Nullable Map<String, Object> parent, String key) {
        return parent == null ? Map.of() : map(parent.get(key));
    }

    public static List<Map<String, Object>> maps(@Nullable Object value) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (value instanceof List<?> list) {
            for (Object element : list) {
                if (element instanceof Map<?, ?>) {
                    out.add(map(element));
                }
            }
        }
        return out;
    }

    public static List<Map<String, Object>> maps(@Nullable Map<String, Object> parent, String key) {
        return parent == null ? List.of() : maps(parent.get(key));
    }

    public static List<String> texts(@Nullable Object value) {
        List<String> out = new ArrayList<>();
        if (value instanceof List<?> list) {
            for (Object element : list) {
                if (element != null && !String.valueOf(element).isBlank()) {
                    out.add(String.valueOf(element).strip());
                }
            }
        }
        return out;
    }

    public static List<String> texts(@Nullable Map<String, Object> parent, String key) {
        return parent == null ? List.of() : texts(parent.get(key));
    }

    /** An ordered, mutable JSON object built from key-value pairs; null values are left out. */
    public static Map<String, Object> object(Object... pairs) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            if (pairs[i + 1] != null) {
                out.put((String) pairs[i], pairs[i + 1]);
            }
        }
        return out;
    }

    /** All string leaves of a tree in document order, joined by spaces (search text, similarity). */
    public static String strings(@Nullable Object node) {
        StringBuilder out = new StringBuilder();
        collect(node, out);
        return out.toString().strip();
    }

    private static void collect(@Nullable Object node, StringBuilder out) {
        if (node instanceof String text) {
            out.append(text).append(' ');
        } else if (node instanceof Map<?, ?> map) {
            map.values().forEach(value -> collect(value, out));
        } else if (node instanceof List<?> list) {
            list.forEach(value -> collect(value, out));
        }
    }
}
