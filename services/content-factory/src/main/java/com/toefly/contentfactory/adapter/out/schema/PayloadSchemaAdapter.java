package com.toefly.contentfactory.adapter.out.schema;

import com.toefly.contentfactory.application.port.out.PayloadSchemaPort;
import com.toefly.contentfactory.domain.task.TaskType;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Checks a payload against {@code classpath:payload-schemas/<TaskType>.schema.json} — the schemas of
 * {@code content/schemas/payload} the seed import uses. Supports the keywords those schemas use: {@code type},
 * {@code properties}, {@code required}, {@code additionalProperties}, {@code items}, {@code enum}, {@code const},
 * bounds and {@code exclusiveMinimum}, lengths, {@code pattern}, {@code uniqueItems}, {@code anyOf}/{@code oneOf}/
 * {@code allOf}, {@code if}/{@code then} and local {@code $ref}.
 */
public class PayloadSchemaAdapter implements PayloadSchemaPort {

    static final int MAX_VIOLATIONS = 10;
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final Map<TaskType, JsonNode> schemas = new EnumMap<>(TaskType.class);

    public PayloadSchemaAdapter() {
        for (TaskType type : TaskType.values()) {
            String path = "/payload-schemas/" + type.name() + ".schema.json";
            try (InputStream in = PayloadSchemaAdapter.class.getResourceAsStream(path)) {
                if (in == null) {
                    throw new IllegalStateException("missing schema " + path);
                }
                schemas.put(type, JSON.readTree(in));
            } catch (IOException e) {
                throw new IllegalStateException("unreadable schema " + path, e);
            }
        }
    }

    @Override
    public List<String> violations(TaskType type, Map<String, Object> payload) {
        JsonNode root = schemas.get(type);
        List<String> out = new ArrayList<>();
        check(root, root, JSON.valueToTree(payload), "$", out);
        return out.size() > MAX_VIOLATIONS ? List.copyOf(out.subList(0, MAX_VIOLATIONS)) : List.copyOf(out);
    }

    private void check(JsonNode root, JsonNode schema, JsonNode value, String path, List<String> out) {
        if (out.size() > MAX_VIOLATIONS) {
            return;
        }
        if (schema.has("$ref")) {
            JsonNode target = resolve(root, schema.path("$ref").asString(""));
            if (target == null) {
                out.add(path + ": unresolved $ref " + schema.path("$ref").asString(""));
                return;
            }
            check(root, target, value, path, out);
        }
        if (schema.has("anyOf") || schema.has("oneOf")) {
            JsonNode options = schema.has("anyOf") ? schema.path("anyOf") : schema.path("oneOf");
            boolean any = false;
            for (JsonNode option : options) {
                List<String> trial = new ArrayList<>();
                check(root, option, value, path, trial);
                if (trial.isEmpty()) {
                    any = true;
                    break;
                }
            }
            if (!any) {
                out.add(path + ": matches none of the allowed shapes");
            }
        }
        for (JsonNode part : schema.path("allOf")) {
            check(root, part, value, path, out);
        }
        if (schema.has("if")) {
            List<String> trial = new ArrayList<>();
            check(root, schema.path("if"), value, path, trial);
            if (trial.isEmpty() && schema.has("then")) {
                check(root, schema.path("then"), value, path, out);
            } else if (!trial.isEmpty() && schema.has("else")) {
                check(root, schema.path("else"), value, path, out);
            }
        }
        if (schema.has("type") && !typeMatches(schema.path("type"), value)) {
            out.add(path + ": expected " + schema.path("type") + ", got " + value.getNodeType());
            return;
        }
        if (schema.has("enum")) {
            boolean found = false;
            for (JsonNode option : schema.path("enum")) {
                found |= option.equals(value);
            }
            if (!found) {
                out.add(path + ": must be one of " + schema.path("enum"));
            }
        }
        if (schema.has("const") && !schema.path("const").equals(value)) {
            out.add(path + ": must be " + schema.path("const"));
        }
        if (value.isNumber()) {
            double number = value.asDouble();
            if (schema.has("minimum") && number < schema.path("minimum").asDouble()) {
                out.add(path + ": must be >= " + schema.path("minimum"));
            }
            if (schema.has("maximum") && number > schema.path("maximum").asDouble()) {
                out.add(path + ": must be <= " + schema.path("maximum"));
            }
            if (schema.has("exclusiveMinimum")
                    && number <= schema.path("exclusiveMinimum").asDouble()) {
                out.add(path + ": must be > " + schema.path("exclusiveMinimum"));
            }
        }
        if (value.isString()) {
            String text = value.asString();
            if (schema.has("minLength")
                    && text.length() < schema.path("minLength").asInt()) {
                out.add(path + ": shorter than " + schema.path("minLength"));
            }
            if (schema.has("maxLength")
                    && text.length() > schema.path("maxLength").asInt()) {
                out.add(path + ": longer than " + schema.path("maxLength"));
            }
            if (schema.has("pattern")
                    && !Pattern.compile(schema.path("pattern").asString())
                            .matcher(text)
                            .find()) {
                out.add(path + ": does not match " + schema.path("pattern").asString());
            }
        }
        if (value.isArray()) {
            if (schema.has("minItems") && value.size() < schema.path("minItems").asInt()) {
                out.add(path + ": fewer than " + schema.path("minItems") + " items");
            }
            if (schema.has("maxItems") && value.size() > schema.path("maxItems").asInt()) {
                out.add(path + ": more than " + schema.path("maxItems") + " items");
            }
            if (schema.path("uniqueItems").asBoolean(false)) {
                Set<JsonNode> seen = new HashSet<>();
                for (JsonNode element : value) {
                    if (!seen.add(element)) {
                        out.add(path + ": items are not unique");
                        break;
                    }
                }
            }
            if (schema.path("items").isObject()) {
                for (int i = 0; i < value.size(); i++) {
                    check(root, schema.path("items"), value.get(i), path + "[" + i + "]", out);
                }
            }
        }
        if (value.isObject()) {
            for (JsonNode required : schema.path("required")) {
                if (!value.has(required.asString())) {
                    out.add(path + ": missing required property " + required.asString());
                }
            }
            JsonNode properties = schema.path("properties");
            for (String name : value.propertyNames()) {
                if (properties.has(name)) {
                    check(root, properties.path(name), value.path(name), path + "." + name, out);
                } else if (schema.path("additionalProperties").isBoolean()
                        && !schema.path("additionalProperties").asBoolean()) {
                    out.add(path + ": unexpected property " + name);
                } else if (schema.path("additionalProperties").isObject()) {
                    check(root, schema.path("additionalProperties"), value.path(name), path + "." + name, out);
                }
            }
        }
    }

    private static @Nullable JsonNode resolve(JsonNode root, String ref) {
        if (!ref.startsWith("#/")) {
            return null;
        }
        JsonNode node = root;
        for (String part : ref.substring(2).split("/")) {
            node = node.path(part.replace("~1", "/").replace("~0", "~"));
        }
        return node.isMissingNode() ? null : node;
    }

    private static boolean typeMatches(JsonNode type, JsonNode value) {
        if (type.isArray()) {
            for (JsonNode option : type) {
                if (typeMatches(option, value)) {
                    return true;
                }
            }
            return false;
        }
        return switch (type.asString("")) {
            case "object" -> value.isObject();
            case "array" -> value.isArray();
            case "string" -> value.isString();
            case "integer" ->
                value.isIntegralNumber() || (value.isNumber() && value.asDouble() == Math.rint(value.asDouble()));
            case "number" -> value.isNumber();
            case "boolean" -> value.isBoolean();
            case "null" -> value.isNull();
            default -> true;
        };
    }
}
