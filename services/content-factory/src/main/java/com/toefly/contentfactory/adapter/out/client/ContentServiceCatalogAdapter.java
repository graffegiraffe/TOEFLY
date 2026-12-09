package com.toefly.contentfactory.adapter.out.client;

import com.toefly.contentfactory.application.port.out.AiUnavailableException;
import com.toefly.contentfactory.application.port.out.ContentCatalogPort;
import com.toefly.contentfactory.domain.similarity.Similarity;
import com.toefly.contentfactory.domain.task.TaskType;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * content-service, group {@code content} (500 ms / 2 s, docs/05 §9.3.1): {@code GET /internal/v1/item-sets/examples}
 * and {@code POST /internal/v1/item-sets/similarity-check}. A failure postpones the job like an AI outage: generation
 * without examples or without the duplicate check is not wanted (docs/05 §9.2).
 */
public class ContentServiceCatalogAdapter implements ContentCatalogPort {

    private final RestClient content;
    private final JsonMapper json;

    public ContentServiceCatalogAdapter(RestClient content, JsonMapper json) {
        this.content = content;
        this.json = json;
    }

    @Override
    public List<Example> examples(TaskType type, double targetB, @Nullable String topic, int limit) {
        JsonNode body = get(uri -> {
            uri.path("/internal/v1/item-sets/examples")
                    .queryParam("taskType", type.name())
                    .queryParam("targetB", targetB)
                    .queryParam("limit", limit);
            if (topic != null) {
                uri.queryParam("topic", topic);
            }
            return uri.build();
        });
        List<Example> examples = new ArrayList<>();
        for (JsonNode item : body.path("items")) {
            @SuppressWarnings("unchecked")
            Map<String, Object> payload = json.convertValue(item.path("payload"), LinkedHashMap.class);
            examples.add(new Example(
                    UUID.fromString(item.path("itemSetId").asString()),
                    item.path("topic").asString(""),
                    payload));
        }
        return examples;
    }

    @Override
    public Similarity similarity(TaskType type, String text) {
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("taskType", type.name());
        request.put("text", text);
        request.put("excludeItemSetIds", List.of());
        JsonNode body;
        try {
            String raw = content.post()
                    .uri("/internal/v1/item-sets/similarity-check")
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .body(request)
                    .retrieve()
                    .body(String.class);
            body = json.readTree(raw == null ? "{}" : raw);
        } catch (RestClientException failure) {
            throw unavailable("similarity-check", failure);
        }
        JsonNode cosine = body.path("maxCosine");
        return new Similarity(
                cosine.isNumber() ? cosine.asDouble() : null,
                body.path("maxNgramOverlap").asDouble(0),
                body.path("longestCommonRunWords").asInt(0));
    }

    private JsonNode get(java.util.function.Function<org.springframework.web.util.UriBuilder, java.net.URI> uri) {
        try {
            String raw = content.get()
                    .uri(uri)
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .body(String.class);
            return json.readTree(raw == null ? "{}" : raw);
        } catch (RestClientException failure) {
            throw unavailable("examples", failure);
        }
    }

    private static AiUnavailableException unavailable(String operation, RuntimeException failure) {
        return new AiUnavailableException(
                "content-service " + operation + " failed: " + failure.getMessage(), null, false, failure);
    }
}
