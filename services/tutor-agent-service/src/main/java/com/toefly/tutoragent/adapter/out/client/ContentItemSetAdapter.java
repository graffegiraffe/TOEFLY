package com.toefly.tutoragent.adapter.out.client;

import com.toefly.tutoragent.application.port.out.ContentItemSetPort;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Loads an ItemSet for InterviewerAgent from content-service. */
public class ContentItemSetAdapter implements ContentItemSetPort {

    private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() {};

    private final RestClient content;
    private final JsonMapper json;

    public ContentItemSetAdapter(RestClient content, JsonMapper json) {
        this.content = content;
        this.json = json;
    }

    @Override
    public Optional<ItemSetView> find(UUID itemSetId) {
        JsonNode set;
        try {
            set = content.get()
                    .uri("/internal/v1/item-sets/{id}", itemSetId)
                    .retrieve()
                    .body(JsonNode.class);
        } catch (HttpClientErrorException failure) {
            if (failure.getStatusCode() == HttpStatus.NOT_FOUND) {
                return Optional.empty();
            }
            throw new IllegalStateException("content-service unavailable", failure);
        } catch (RestClientException failure) {
            throw new IllegalStateException("content-service unreachable", failure);
        }
        if (set == null) {
            return Optional.empty();
        }
        Map<String, Object> payload = json.convertValue(set.path("payload"), MAP);
        return Optional.of(new ItemSetView(
                itemSetId,
                set.path("version").asInt(1),
                set.path("taskType").asString(""),
                set.path("status").asString("PUBLISHED"),
                payload == null ? Map.of() : payload));
    }
}
