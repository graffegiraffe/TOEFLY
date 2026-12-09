package com.toefly.notification.adapter.out.persistence;

import com.toefly.notification.domain.notification.NameRef;
import com.toefly.notification.domain.notification.NotificationPayload;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/** {@code notification.payload}: {@code {params, link, names{param: {userId, fallback, possessive}}, title, body}}. */
final class PayloadJson {

    private PayloadJson() {}

    static String write(JsonMapper json, NotificationPayload payload) {
        ObjectNode root = json.createObjectNode();
        ObjectNode params = root.putObject("params");
        payload.params().forEach(params::put);
        root.put("link", payload.link());
        ObjectNode names = root.putObject("names");
        payload.names()
                .forEach((name, ref) -> names.putObject(name)
                        .put("userId", ref.userId().toString())
                        .put("fallback", ref.fallback())
                        .put("possessive", ref.possessive()));
        root.put("title", payload.title());
        root.put("body", payload.body());
        return json.writeValueAsString(root);
    }

    static NotificationPayload read(JsonMapper json, String text) {
        JsonNode root = json.readTree(text);
        Map<String, String> params = new LinkedHashMap<>();
        root.path("params")
                .properties()
                .forEach(entry -> params.put(entry.getKey(), entry.getValue().asString()));
        Map<String, NameRef> names = new LinkedHashMap<>();
        root.path("names")
                .properties()
                .forEach(entry -> names.put(
                        entry.getKey(),
                        new NameRef(
                                UUID.fromString(entry.getValue().path("userId").asString()),
                                entry.getValue().path("fallback").asString(""),
                                entry.getValue().path("possessive").asBoolean(false))));
        return new NotificationPayload(params, text(root, "link"), names, text(root, "title"), text(root, "body"));
    }

    private static @Nullable String text(JsonNode root, String field) {
        JsonNode value = root.get(field);
        return value == null || value.isNull() ? null : value.asString();
    }
}
