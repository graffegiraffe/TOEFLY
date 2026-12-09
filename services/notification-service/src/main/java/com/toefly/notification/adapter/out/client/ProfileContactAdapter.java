package com.toefly.notification.adapter.out.client;

import com.toefly.notification.application.port.out.ContactPort;
import com.toefly.notification.application.port.out.DeliveryUnavailableException;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * profile-service, group {@code profile} (500 ms / 2 s, docs/05 §9.2): {@code GET /internal/v1/users/{userId}/contact}.
 * {@code 404} is an unknown or deleted user; any other failure is retried by the dispatcher.
 */
public class ProfileContactAdapter implements ContactPort {

    private final RestClient profile;
    private final JsonMapper json;

    public ProfileContactAdapter(RestClient profile, JsonMapper json) {
        this.profile = profile;
        this.json = json;
    }

    @Override
    public Optional<Contact> contact(UUID userId) {
        String body;
        try {
            body = profile.get()
                    .uri("/internal/v1/users/{userId}/contact", userId)
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .body(String.class);
        } catch (HttpClientErrorException failure) {
            if (failure.getStatusCode().isSameCodeAs(HttpStatus.NOT_FOUND)) {
                return Optional.empty();
            }
            throw new DeliveryUnavailableException("profile-service: " + failure.getStatusCode(), failure);
        } catch (RestClientException failure) {
            throw new DeliveryUnavailableException("profile-service unavailable", failure);
        }
        JsonNode contact = json.readTree(body == null ? "{}" : body);
        String email = contact.path("email").asString("");
        if (email.isBlank()) {
            return Optional.empty();
        }
        JsonNode name = contact.get("displayName");
        return Optional.of(new Contact(
                email,
                name == null || name.isNull() ? null : name.asString(),
                contact.path("explanationLanguage").asString("en")));
    }
}
