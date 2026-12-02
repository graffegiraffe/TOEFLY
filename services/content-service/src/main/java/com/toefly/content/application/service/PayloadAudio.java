package com.toefly.content.application.service;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/** JSON Pointer helpers for AudioRef fields filled by speech-service (ADR-0036). */
final class PayloadAudio {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private PayloadAudio() {}

    static String write(String payload, String pointer, String url, double durationSeconds, String voice) {
        JsonNode root = JSON.readTree(payload);
        if (!(root instanceof ObjectNode)) {
            return payload;
        }
        ObjectNode audio = ensureObject(root, pointer);
        if (audio == null) {
            return payload;
        }
        audio.put("url", url);
        audio.put("origin", "TTS");
        if (!audio.hasNonNull("accent")) {
            audio.put("accent", accentOf(voice));
        }
        audio.put("durationSeconds", durationSeconds);
        audio.put("voiceId", voice);
        audio.remove("durationEstimated");
        return JSON.writeValueAsString(root);
    }

    static boolean allTtsReady(String payload) {
        return missingTts(JSON.readTree(payload)) == 0;
    }

    static int missingTts(JsonNode node) {
        int missing = 0;
        if (node.isObject()) {
            if (isTtsRef(node) && !node.path("url").isTextual()) {
                missing++;
            }
            for (JsonNode child : node) {
                missing += missingTts(child);
            }
        } else if (node.isArray()) {
            for (JsonNode child : node) {
                missing += missingTts(child);
            }
        }
        return missing;
    }

    private static boolean isTtsRef(JsonNode node) {
        return "TTS".equals(node.path("origin").asString(null)) && node.has("durationSeconds");
    }

    private static @org.jspecify.annotations.Nullable ObjectNode ensureObject(JsonNode root, String pointer) {
        if (!pointer.startsWith("/")) {
            return null;
        }
        String[] parts = pointer.substring(1).split("/");
        JsonNode current = root;
        for (int i = 0; i < parts.length; i++) {
            String part = parts[i].replace("~1", "/").replace("~0", "~");
            boolean last = i == parts.length - 1;
            if (current instanceof ObjectNode object) {
                JsonNode next = object.get(part);
                if (next == null || next.isNull()) {
                    ObjectNode created = object.putObject(part);
                    if (last) {
                        return created;
                    }
                    current = created;
                } else if (last) {
                    if (next instanceof ObjectNode existing) {
                        return existing;
                    }
                    ObjectNode replaced = object.putObject(part);
                    return replaced;
                } else {
                    current = next;
                }
            } else if (current.isArray() && part.matches("\\d+")) {
                int index = Integer.parseInt(part);
                if (index < 0 || index >= current.size()) {
                    return null;
                }
                current = current.get(index);
                if (last) {
                    return current instanceof ObjectNode object ? object : null;
                }
            } else {
                return null;
            }
        }
        return null;
    }

    private static String accentOf(String voice) {
        if (voice.startsWith("en-GB")) {
            return "UK";
        }
        if (voice.startsWith("en-AU")) {
            return "AU";
        }
        if (voice.startsWith("en-CA")) {
            return "CA";
        }
        return "US";
    }
}
