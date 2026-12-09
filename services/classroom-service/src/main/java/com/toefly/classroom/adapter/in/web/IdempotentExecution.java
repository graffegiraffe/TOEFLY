package com.toefly.classroom.adapter.in.web;

import com.toefly.classroom.application.port.in.IdempotencyUseCase;
import com.toefly.classroom.application.port.in.IdempotencyUseCase.StoredResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * POST operations with an Idempotency-Key (docs/05-api-contracts.md §2.6): the first request runs and its response
 * is stored for 24 hours; a repeat with the same key and body gets that response with
 * {@code Idempotent-Replayed: true}, a repeat with another body {@code 422 idempotency-key-reuse}.
 */
@Component
class IdempotentExecution {

    static final String REPLAYED = "Idempotent-Replayed";

    private final IdempotencyUseCase idempotency;
    private final JsonMapper json;

    IdempotentExecution(IdempotencyUseCase idempotency, JsonMapper json) {
        this.idempotency = idempotency;
        this.json = json;
    }

    <T> ResponseEntity<T> run(
            UUID userId, UUID key, String operation, @Nullable Object request, Class<T> type, Supplier<T> work) {
        String hash = hash(operation + "|" + (request == null ? "" : json.writeValueAsString(request)));
        Optional<StoredResponse> stored = idempotency.begin(userId, key.toString(), operation, hash);
        if (stored.isPresent()) {
            return ResponseEntity.status(stored.get().status())
                    .header(REPLAYED, "true")
                    .body(json.readValue(stored.get().body(), type));
        }
        try {
            T body = work.get();
            idempotency.complete(userId, key.toString(), HttpStatus.CREATED.value(), json.writeValueAsString(body));
            return ResponseEntity.status(HttpStatus.CREATED).body(body);
        } catch (RuntimeException failure) {
            idempotency.release(userId, key.toString());
            throw failure;
        }
    }

    private static String hash(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
