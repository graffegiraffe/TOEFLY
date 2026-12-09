package com.toefly.apigateway.adapter;

import static org.assertj.core.api.Assertions.assertThat;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.toefly.apigateway.ApiGatewayApplication;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.http.ResponseCookie;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.util.UriComponentsBuilder;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Testcontainers;
import reactor.core.publisher.Mono;
import reactor.netty.DisposableServer;
import reactor.netty.http.server.HttpServer;
import reactor.netty.http.server.HttpServerResponse;
import reactor.netty.resources.LoopResources;

/**
 * docs/10-security-privacy.md §4.2: the web session lives in Valkey, so a user who signed in keeps the session and its
 * roles across a restart of api-gateway and across refreshes of the access token. The full Authorization Code flow
 * runs against a stub Keycloak with signed tokens; the restart is a second application context on the same Valkey.
 */
@Testcontainers(disabledWithoutDocker = true)
class SessionRestartIT {

    static final String CLIENT = "toefly-web-bff";
    static final String USER = UUID.randomUUID().toString();

    static final GenericContainer<?> VALKEY = new GenericContainer<>("valkey/valkey:8.1").withExposedPorts(6379);
    static final AtomicReference<String> NONCE = new AtomicReference<>();
    /** Shorter than the refresh skew of 60 s: every request that needs the token refreshes it. */
    static final long ACCESS_LIFETIME = 30;

    static final AtomicInteger REFRESHES = new AtomicInteger();

    static final LoopResources LOOPS = LoopResources.create("keycloak-stub");

    static RSAKey key;
    static DisposableServer keycloak;
    static String issuer;

    @BeforeAll
    static void start() throws JOSEException {
        VALKEY.start();
        key = new RSAKeyGenerator(2048).keyID("test").generate();
        String realm = "/realms/toefly/protocol/openid-connect";
        // Own event loops: closing a gateway context disposes the global Reactor Netty resources.
        keycloak = HttpServer.create()
                .runOn(LOOPS)
                .port(0)
                .route(routes -> routes.get(realm + "/certs", (request, response) -> json(response, jwks()))
                        .get(realm + "/userinfo", (request, response) -> json(response, "{\"sub\":\"" + USER + "\"}"))
                        .post(
                                realm + "/token",
                                (request, response) -> request.receive()
                                        .aggregate()
                                        .asString()
                                        .flatMap(form -> Mono.from(json(response, tokens(form))))))
                .bindNow();
        issuer = "http://localhost:" + keycloak.port() + "/realms/toefly";
    }

    @AfterAll
    static void stop() {
        keycloak.disposeNow();
        LOOPS.dispose();
        VALKEY.stop();
    }

    @Test
    @DisplayName("docs/10 §4.2 the roles of a signed-in session survive a gateway restart and token refreshes")
    void rolesSurviveRestartAndRefresh() {
        String session;
        try (ConfigurableApplicationContext gateway = startGateway()) {
            session = signIn(client(gateway));
            assertThat(roles(client(gateway), session)).containsExactly("STUDENT");
        }

        int before = REFRESHES.get();
        try (ConfigurableApplicationContext restarted = startGateway()) {
            assertThat(roles(client(restarted), session)).containsExactly("STUDENT");
        }
        assertThat(REFRESHES.get()).isGreaterThan(before);
    }

    /** Authorization Code with PKCE through the BFF; returns the session cookie after the callback. */
    private static String signIn(WebTestClient client) {
        ResponseCookie first = client.get()
                .uri("/auth/login?returnTo=/today")
                .exchange()
                .expectStatus()
                .isFound()
                .returnResult(Void.class)
                .getResponseCookies()
                .getFirst("toefly_sid");
        assertThat(first).isNotNull();
        String authorize = client.get()
                .uri("/oauth2/authorization/keycloak")
                .cookie("toefly_sid", first.getValue())
                .exchange()
                .expectStatus()
                .isFound()
                .returnResult(Void.class)
                .getResponseHeaders()
                .getLocation()
                .toString();
        var query = UriComponentsBuilder.fromUriString(authorize).build().getQueryParams();
        NONCE.set(decode(query.getFirst("nonce")));
        ResponseCookie signedIn = client.get()
                .uri(builder -> builder.path("/auth/callback")
                        .queryParam("code", "code-1")
                        .queryParam("state", "{state}")
                        .build(decode(query.getFirst("state"))))
                .cookie("toefly_sid", first.getValue())
                .exchange()
                .expectStatus()
                .isFound()
                .expectHeader()
                .location("http://app.toefly.localhost:5173/today")
                .returnResult(Void.class)
                .getResponseCookies()
                .getFirst("toefly_sid");
        assertThat(signedIn).isNotNull();
        return signedIn.getValue();
    }

    @SuppressWarnings("unchecked")
    private static List<String> roles(WebTestClient client, String session) {
        Map<String, Object> body = client.get()
                .uri("/auth/session")
                .cookie("toefly_sid", session)
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody(Map.class)
                .returnResult()
                .getResponseBody();
        assertThat(body).isNotNull();
        return (List<String>) ((Map<String, Object>) body.get("user")).get("roles");
    }

    private static ConfigurableApplicationContext startGateway() {
        return new SpringApplicationBuilder(ApiGatewayApplication.class)
                .run(
                        "--server.port=0",
                        "--spring.data.redis.host=" + VALKEY.getHost(),
                        "--spring.data.redis.port=" + VALKEY.getMappedPort(6379),
                        "--toefly.gateway.keycloak.issuer=" + issuer,
                        "--management.otlp.metrics.export.enabled=false",
                        "--management.tracing.export.enabled=false");
    }

    private static WebTestClient client(ConfigurableApplicationContext gateway) {
        return WebTestClient.bindToServer()
                .baseUrl("http://localhost:" + gateway.getEnvironment().getProperty("local.server.port"))
                .build();
    }

    private static String tokens(String form) {
        boolean refresh = form.contains("grant_type=refresh_token");
        if (refresh) {
            REFRESHES.incrementAndGet();
        }
        Instant now = Instant.now();
        var access = new JWTClaimsSet.Builder()
                .issuer(issuer)
                .subject(USER)
                .audience("toefly-api")
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plusSeconds(ACCESS_LIFETIME)))
                .claim("azp", CLIENT)
                .claim("scope", "openid profile email offline_access")
                .claim("email_verified", true)
                .claim("realm_access", Map.of("roles", List.of("STUDENT", "default-roles-toefly")))
                .build();
        var id = new JWTClaimsSet.Builder()
                .issuer(issuer)
                .subject(USER)
                .audience(CLIENT)
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plusSeconds(300)))
                .claim("azp", CLIENT)
                .claim("email_verified", true);
        if (!refresh) {
            id.claim("nonce", NONCE.get());
        }
        return """
                {"access_token":"%s","token_type":"Bearer","expires_in":%d,"refresh_token":"refresh-%s",\
                "id_token":"%s","scope":"openid profile email offline_access"}""".formatted(sign(access), ACCESS_LIFETIME, UUID.randomUUID(), sign(id.build()));
    }

    private static String sign(JWTClaimsSet claims) {
        try {
            var jwt = new SignedJWT(
                    new JWSHeader.Builder(JWSAlgorithm.RS256)
                            .keyID(key.getKeyID())
                            .build(),
                    claims);
            jwt.sign(new RSASSASigner(key));
            return jwt.serialize();
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String jwks() {
        return new JWKSet(key.toPublicJWK()).toString();
    }

    private static org.reactivestreams.Publisher<Void> json(HttpServerResponse response, String body) {
        return response.header("Content-Type", "application/json").sendString(Mono.just(body));
    }

    private static String decode(String value) {
        return URLDecoder.decode(value, StandardCharsets.UTF_8);
    }
}
