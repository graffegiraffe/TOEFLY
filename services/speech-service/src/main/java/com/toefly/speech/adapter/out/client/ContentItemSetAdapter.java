package com.toefly.speech.adapter.out.client;

import com.toefly.speech.application.port.out.ContentItemSetPort;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Loads an ItemSet payload for Speaking synthesis (ADR-0036). */
@Component
public class ContentItemSetAdapter implements ContentItemSetPort {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() {};

    private final RestClient content;

    public ContentItemSetAdapter(RestClient contentClient) {
        this.content = contentClient;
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
            if (failure.getStatusCode() == HttpStatus.NOT_FOUND || failure.getStatusCode() == HttpStatus.CONFLICT) {
                return Optional.empty();
            }
            throw new IllegalStateException("content-service unavailable", failure);
        } catch (RestClientException failure) {
            throw new IllegalStateException("content-service unreachable", failure);
        }
        if (set == null) {
            return Optional.empty();
        }
        String taskType = set.path("taskType").asString("");
        Map<String, Object> payload = JSON.convertValue(set.path("payload"), MAP);
        return Optional.of(new ItemSetView(itemSetId, set.path("version").asInt(1), taskType, payload));
    }
}
