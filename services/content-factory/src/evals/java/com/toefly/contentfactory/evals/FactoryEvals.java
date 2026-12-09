package com.toefly.contentfactory.evals;

import com.toefly.contentfactory.adapter.out.client.AiGatewayFactoryAdapter;
import com.toefly.contentfactory.adapter.out.client.ContentServiceCatalogAdapter;
import com.toefly.contentfactory.domain.task.TaskType;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * The live side of the {@code item-generation} evals: ai-gateway and content-service of the stand with the service token
 * of {@code svc-content-factory}, and the hashes of the prompt files a report was made with (docs/12 stage 9, decision
 * 18).
 */
final class FactoryEvals {

    static final JsonMapper JSON = JsonMapper.builder().build();
    static final JsonMapper PRETTY =
            JsonMapper.builder().enable(SerializationFeature.INDENT_OUTPUT).build();
    static final Path PROMPTS = Path.of("../ai-gateway/src/main/resources/prompts");
    static final Path REPORTS = Path.of("src/evals/reports");
    static final Path REPORT = REPORTS.resolve("item-generation.json");

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final String tokenUrl =
            env("TOEFLY_TOKEN_URL", "http://localhost:8180/realms/toefly/protocol/openid-connect/token");
    private final String secret = env("SVC_CONTENT_FACTORY_SECRET", "svc-content-factory-local");
    private String token = "";
    private long tokenAt;

    AiGatewayFactoryAdapter ai() {
        return new AiGatewayFactoryAdapter(
                client(env("TOEFLY_AI_GATEWAY_URL", "http://localhost:8095"), Duration.ofSeconds(300)),
                JSON,
                new AiGatewayFactoryAdapter.Prompts("factory.solve", "factory.validate"));
    }

    ContentServiceCatalogAdapter catalog() {
        return new ContentServiceCatalogAdapter(
                client(env("TOEFLY_CONTENT_URL", "http://localhost:8082"), Duration.ofSeconds(30)), JSON);
    }

    /** The prompt files of a run: every generator, the solver and the validator. */
    static List<String> promptKeys() {
        List<String> keys = new ArrayList<>();
        for (TaskType type : TaskType.values()) {
            keys.add(type.promptKey());
        }
        keys.add("factory.solve");
        keys.add("factory.validate");
        return keys;
    }

    static Map<String, String> promptHashes() {
        Map<String, String> hashes = new LinkedHashMap<>();
        for (String key : promptKeys()) {
            hashes.put(key, sha256(PROMPTS.resolve(key).resolve("v1.yaml")));
        }
        return hashes;
    }

    static String sha256(Path file) {
        try {
            return HexFormat.of()
                    .formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file)));
        } catch (IOException | NoSuchAlgorithmException failure) {
            throw new IllegalStateException("cannot hash " + file, failure);
        }
    }

    static JsonNode read(Path file) {
        try {
            return JSON.readTree(Files.readString(file));
        } catch (IOException failure) {
            throw new IllegalStateException("cannot read " + file, failure);
        }
    }

    private RestClient client(String url, Duration read) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(5));
        factory.setReadTimeout(read);
        return RestClient.builder()
                .baseUrl(url)
                .requestFactory(factory)
                .requestInterceptor((request, body, execution) -> {
                    request.getHeaders().setBearerAuth(token());
                    return execution.execute(request, body);
                })
                .build();
    }

    private synchronized String token() {
        if (!token.isEmpty() && System.currentTimeMillis() - tokenAt < 240_000) {
            return token;
        }
        String form = "grant_type=client_credentials&client_id=svc-content-factory&client_secret="
                + URLEncoder.encode(secret, StandardCharsets.UTF_8);
        try {
            HttpResponse<String> response = http.send(
                    HttpRequest.newBuilder(URI.create(tokenUrl))
                            .timeout(Duration.ofSeconds(20))
                            .header("Content-Type", "application/x-www-form-urlencoded")
                            .POST(HttpRequest.BodyPublishers.ofString(form))
                            .build(),
                    HttpResponse.BodyHandlers.ofString());
            token = JSON.readTree(response.body()).path("access_token").asString("");
            if (token.isEmpty()) {
                throw new IllegalStateException("Keycloak gave no token: " + response.statusCode());
            }
            tokenAt = System.currentTimeMillis();
            return token;
        } catch (IOException failure) {
            throw new IllegalStateException("Keycloak is unreachable", failure);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted", interrupted);
        }
    }

    private static String env(String name, String fallback) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? fallback : value;
    }
}
