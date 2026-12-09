package com.toefly.classroom.adapter.out.client;

import com.toefly.classroom.application.port.in.DependencyUnavailableException;
import com.toefly.classroom.application.port.out.TutorSeatsPort;
import java.util.UUID;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.databind.JsonNode;

/**
 * billing-service {@code GET /internal/v1/tutors/{tutorId}/seats} with the token of {@code svc-classroom-service};
 * any failure refuses the acceptance with {@code 503} (fail-closed, docs/05 §9.2).
 */
public class BillingSeatsAdapter implements TutorSeatsPort {

    private final RestClient client;

    public BillingSeatsAdapter(RestClient client) {
        this.client = client;
    }

    @Override
    public Seats seats(UUID tutorId) {
        try {
            JsonNode body = client.get()
                    .uri("/internal/v1/tutors/{tutorId}/seats", tutorId)
                    .retrieve()
                    .body(JsonNode.class);
            if (body == null) {
                throw new DependencyUnavailableException("billing-service", new IllegalStateException("empty body"));
            }
            return new Seats(
                    body.path("seatLimit").asInt(0),
                    body.path("seatsUsed").asInt(0),
                    body.path("seatsFree").asInt(0));
        } catch (RestClientException failure) {
            throw new DependencyUnavailableException("billing-service", failure);
        }
    }
}
