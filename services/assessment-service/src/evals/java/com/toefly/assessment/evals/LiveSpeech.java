package com.toefly.assessment.evals;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.jspecify.annotations.Nullable;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;

/**
 * The speech side of the live SpeakingGrader evals (docs/12 phase 6, decision 15): every spoken line of a case is
 * voiced by Azure TTS through ai-gateway as 16 kHz mono PCM, served to ai-gateway from a local HTTP server, then
 * transcribed (Whisper) and assessed (Azure pronunciation) the way speech-service does it. Measured items are cached
 * under {@code evals/data/speaking-live/} so a rerun does not spend the Azure F0 quota again.
 */
final class LiveSpeech implements AutoCloseable {

    static final String WAV_FORMAT = "riff-16khz-16bit-mono-pcm";
    static final List<String> VOICES = List.of(
            "en-US-AvaMultilingualNeural",
            "en-GB-SoniaNeural",
            "en-US-AndrewMultilingualNeural",
            "en-AU-NatashaNeural");
    static final UUID EVAL_USER = UUID.fromString("00000000-0000-4000-8000-0000000e0a16");

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final String aiGatewayUrl;
    private final String tokenUrl;
    private final String clientSecret;
    private final Path cache;
    private final HttpServer server;
    private final Map<String, byte[]> clips = new ConcurrentHashMap<>();
    private @Nullable String token;
    private long tokenAt;

    private LiveSpeech(String aiGatewayUrl, String tokenUrl, String clientSecret, Path cache) throws IOException {
        this.aiGatewayUrl = aiGatewayUrl;
        this.tokenUrl = tokenUrl;
        this.clientSecret = clientSecret;
        this.cache = cache;
        this.server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/clips/", exchange -> {
            String name = exchange.getRequestURI().getPath().substring("/clips/".length());
            byte[] wav = clips.get(name);
            if (wav == null) {
                exchange.sendResponseHeaders(404, -1);
            } else {
                exchange.getResponseHeaders().add("Content-Type", "audio/wav");
                exchange.sendResponseHeaders(200, wav.length);
                try (OutputStream out = exchange.getResponseBody()) {
                    out.write(wav);
                }
            }
            exchange.close();
        });
        server.start();
    }

    static LiveSpeech fromEnvironment() throws IOException {
        return new LiveSpeech(
                env("TOEFLY_AI_GATEWAY_URL", "http://localhost:8095"),
                env("TOEFLY_TOKEN_URL", "http://localhost:8180/realms/toefly/protocol/openid-connect/token"),
                env("SVC_ASSESSMENT_SERVICE_SECRET", "svc-assessment-service-local"),
                EvalSupport.root().resolve("evals/data/speaking-live"));
    }

    /** A client for the production {@code AiGatewayGradingAdapter}: meaning checks and interview content passes. */
    RestClient gradingClient() {
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(Duration.ofMinutes(6));
        return RestClient.builder()
                .baseUrl(aiGatewayUrl)
                .requestFactory(factory)
                .requestInterceptor((request, body, execution) -> {
                    request.getHeaders().setBearerAuth(token());
                    return execution.execute(request, body);
                })
                .build();
    }

    /** The case with every item's transcript, scores and word timings measured from real audio. */
    SpeakingEvalCase measure(SpeakingEvalCase c) throws IOException {
        Path cached = cache.resolve(c.id() + ".json");
        if (Files.exists(cached)) {
            return EvalDataset.JSON.readValue(Files.readString(cached), SpeakingEvalCase.class);
        }
        boolean scripted = "LISTEN_AND_REPEAT".equals(c.taskType());
        List<SpeakingEvalCase.Item> items = new ArrayList<>();
        for (SpeakingEvalCase.Item item : c.items()) {
            String voice = VOICES.get(Math.floorMod((c.id() + item.ordinal()).hashCode(), VOICES.size()));
            String name = c.id() + "-" + item.ordinal() + ".wav";
            clips.put(name, synthesize(item.transcript(), voice));
            String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/clips/" + name;
            JsonNode transcript = transcribe(url);
            JsonNode pronunciation = assess(url, scripted ? item.referenceOrQuestion() : null);
            List<SpeakingEvalCase.Word> words = new ArrayList<>();
            for (JsonNode word : transcript.path("words")) {
                words.add(new SpeakingEvalCase.Word(
                        word.path("w").asString(""),
                        (int) Math.round(word.path("start").asDouble(0) * 1000),
                        (int) Math.round(word.path("end").asDouble(0) * 1000),
                        word.path("p").isNumber() ? word.path("p").asDouble() : null));
            }
            boolean assessed = "ASSESSED".equals(pronunciation.path("status").asString("ASSESSED"));
            items.add(new SpeakingEvalCase.Item(
                    item.ordinal(),
                    item.referenceOrQuestion(),
                    transcript.path("text").asString(""),
                    (int) Math.round(transcript.path("durationSec").asDouble(0) * 1000),
                    number(pronunciation, "accuracy"),
                    number(pronunciation, "fluency"),
                    number(pronunciation, "prosody"),
                    pronunciation.path("recognizedText").asString(null),
                    assessed,
                    null,
                    null,
                    words));
        }
        SpeakingEvalCase measured = new SpeakingEvalCase(
                c.id(),
                c.taskType(),
                c.topic(),
                c.taskPrompt(),
                c.version(),
                items,
                c.goldScores(),
                c.split(),
                c.goldSource(),
                c.distortionOf(),
                c.distortion());
        Files.createDirectories(cache);
        Files.writeString(cached, EvalDataset.JSON.writerWithDefaultPrettyPrinter().writeValueAsString(measured));
        return measured;
    }

    private byte[] synthesize(String text, String voice) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("text", text);
        body.put("voice", voice);
        body.put("format", WAV_FORMAT);
        body.put("userId", EVAL_USER);
        HttpResponse<byte[]> response = send("/internal/v1/ai/speech-syntheses", body, HttpResponse.BodyHandlers.ofByteArray());
        byte[] wav = response.body();
        if (wav.length < 44 || !new String(wav, 0, 4, StandardCharsets.US_ASCII).equals("RIFF")) {
            throw new IllegalStateException("TTS did not return a WAV for " + voice);
        }
        return wav;
    }

    private JsonNode transcribe(String url) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("audioUrl", url);
        body.put("language", "en");
        body.put("userId", EVAL_USER);
        body.put("feature", "evals");
        return EvalDataset.JSON.readTree(
                send("/internal/v1/ai/transcriptions", body, HttpResponse.BodyHandlers.ofString()).body());
    }

    private JsonNode assess(String url, @Nullable String reference) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("audioUrl", url);
        body.put("mode", reference == null ? "UNSCRIPTED" : "SCRIPTED");
        body.put("referenceText", reference);
        body.put("locale", "en-US");
        body.put("enableProsody", true);
        body.put("enableMiscue", true);
        body.put("granularity", "PHONEME");
        body.put("userId", EVAL_USER);
        body.put("feature", "evals");
        return EvalDataset.JSON.readTree(
                send("/internal/v1/ai/pronunciation-assessments", body, HttpResponse.BodyHandlers.ofString()).body());
    }

    private <T> HttpResponse<T> send(String path, Object body, HttpResponse.BodyHandler<T> handler) {
        for (int attempt = 1; ; attempt++) {
            try {
                HttpRequest request = HttpRequest.newBuilder(URI.create(aiGatewayUrl + path))
                        .timeout(Duration.ofMinutes(3))
                        .header("Authorization", "Bearer " + token())
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(EvalDataset.JSON.writeValueAsString(body)))
                        .build();
                HttpResponse<T> response = http.send(request, handler);
                int status = response.statusCode();
                if (status == 200) {
                    return response;
                }
                if ((status == 429 || status == 503 || status == 401) && attempt < 6) {
                    if (status == 401) {
                        synchronized (this) {
                            token = null;
                        }
                    }
                    long wait = response.headers().firstValue("Retry-After").map(Long::parseLong).orElse(10L);
                    Thread.sleep(Duration.ofSeconds(Math.min(wait, 120)));
                    continue;
                }
                Object text = response.body() instanceof byte[] bytes
                        ? new String(bytes, StandardCharsets.UTF_8)
                        : response.body();
                throw new IllegalStateException(path + " answered " + status + ": " + text);
            } catch (IOException failure) {
                throw new IllegalStateException(path + " unreachable", failure);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("interrupted", interrupted);
            }
        }
    }

    private synchronized String token() {
        if (token != null && System.currentTimeMillis() - tokenAt < 240_000) {
            return token;
        }
        String form = "grant_type=client_credentials&client_id=svc-assessment-service&client_secret="
                + URLEncoder.encode(clientSecret, StandardCharsets.UTF_8);
        try {
            HttpResponse<String> response = http.send(
                    HttpRequest.newBuilder(URI.create(tokenUrl))
                            .header("Content-Type", "application/x-www-form-urlencoded")
                            .POST(HttpRequest.BodyPublishers.ofString(form))
                            .build(),
                    HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                throw new IllegalStateException("token " + response.statusCode());
            }
            token = EvalDataset.JSON.readTree(response.body()).path("access_token").asString();
            tokenAt = System.currentTimeMillis();
            return token;
        } catch (IOException failure) {
            throw new IllegalStateException("Keycloak unreachable", failure);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted", interrupted);
        }
    }

    private static @Nullable Double number(JsonNode node, String field) {
        return node.path(field).isNumber() ? node.path(field).asDouble() : null;
    }

    private static String env(String name, String fallback) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? fallback : value;
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
