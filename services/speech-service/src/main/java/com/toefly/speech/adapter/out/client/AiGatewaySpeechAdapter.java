package com.toefly.speech.adapter.out.client;

import com.toefly.speech.application.port.out.AiSpeechPort;
import com.toefly.speech.domain.recording.PronunciationMode;
import com.toefly.speech.domain.recording.PronunciationResult;
import com.toefly.speech.domain.recording.PronunciationStatus;
import com.toefly.speech.domain.recording.SapiIpa;
import com.toefly.speech.domain.recording.Transcript;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Whisper, Azure pronunciation and neural TTS of ai-gateway. */
public class AiGatewaySpeechAdapter implements AiSpeechPort {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String FILLER_PROMPT = "Umm, let me think like, hmm... Okay, here's what I'm, like, thinking.";

    private final RestClient ai;

    public AiGatewaySpeechAdapter(RestClient ai) {
        this.ai = ai;
    }

    @Override
    public TranscriptResult transcribe(String audioUrl, @Nullable UUID userId, @Nullable String feature) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("audioUrl", audioUrl);
        body.put("language", "en");
        body.put("prompt", FILLER_PROMPT);
        body.put("userId", userId);
        body.put("feature", feature);
        JsonNode response = postJson("/internal/v1/ai/transcriptions", body);
        List<Transcript.Word> words = new ArrayList<>();
        for (JsonNode word : response.path("words")) {
            words.add(new Transcript.Word(
                    word.path("w").asString(""),
                    Math.round(word.path("start").asDouble(0) * 1000),
                    Math.round(word.path("end").asDouble(0) * 1000),
                    word.path("p").isMissingNode() || word.path("p").isNull()
                            ? null
                            : word.path("p").asDouble()));
        }
        JsonNode stamp = response.path("aiStamp");
        long durationMs = Math.round(response.path("durationSec").asDouble(0) * 1000);
        Transcript transcript = new Transcript(
                UUID.randomUUID(), // overwritten by the caller with the recording id
                true,
                response.path("text").asString(""),
                words,
                durationMs,
                "en",
                stamp.path("provider").asString(null),
                stamp.path("model").asString(null),
                false);
        return new TranscriptResult(
                transcript,
                stamp.path("provider").asString(""),
                stamp.path("model").asString(""));
    }

    @Override
    public PronunciationOutcome assess(
            String audioUrl,
            PronunciationMode mode,
            @Nullable String referenceText,
            String locale,
            @Nullable UUID userId,
            @Nullable String feature) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("audioUrl", audioUrl);
        body.put("mode", mode.name());
        body.put("referenceText", referenceText);
        body.put("locale", locale);
        body.put("enableProsody", true);
        body.put("enableMiscue", true);
        body.put("granularity", "PHONEME");
        body.put("userId", userId);
        body.put("feature", feature);
        JsonNode response = postJson("/internal/v1/ai/pronunciation-assessments", body);
        List<PronunciationResult.AssessedWord> words = new ArrayList<>();
        for (JsonNode word : response.path("words")) {
            List<PronunciationResult.Phoneme> phonemes = new ArrayList<>();
            for (JsonNode phoneme : word.path("phonemes")) {
                phonemes.add(new PronunciationResult.Phoneme(
                        SapiIpa.ipa(phoneme.path("p").asString("")),
                        phoneme.path("accuracy").asDouble(0)));
            }
            words.add(new PronunciationResult.AssessedWord(
                    word.path("word").asString(""),
                    word.path("accuracy").asDouble(0),
                    word.path("errorType").asString("None"),
                    word.path("offsetMs").asLong(0),
                    word.path("durationMs").asLong(0),
                    phonemes));
        }
        PronunciationResult result = new PronunciationResult(
                UUID.randomUUID(),
                mode,
                PronunciationStatus.ASSESSED,
                false,
                referenceText,
                response.path("accuracy").asDouble(),
                response.path("fluency").asDouble(),
                response.path("completeness").isNull()
                        ? null
                        : response.path("completeness").asDouble(),
                response.path("prosody").isNull()
                        ? null
                        : response.path("prosody").asDouble(),
                response.path("pronScore").asDouble(),
                response.path("recognizedText").asString(null),
                words);
        return new PronunciationOutcome(result);
    }

    @Override
    public SynthesisResult synthesize(String ssml, String voice, @Nullable UUID userId) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("ssml", ssml);
        body.put("voice", voice);
        body.put("userId", userId);
        try {
            var response = ai.post()
                    .uri("/internal/v1/ai/speech-syntheses")
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.parseMediaType("audio/mpeg"))
                    .body(body)
                    .retrieve()
                    .toEntity(byte[].class);
            byte[] audio = response.getBody() == null ? new byte[0] : response.getBody();
            boolean cached = "true".equalsIgnoreCase(response.getHeaders().getFirst("X-Toefly-Cache-Hit"));
            return new SynthesisResult(audio, cached, voice);
        } catch (RestClientResponseException failure) {
            throw mapError(failure);
        } catch (RestClientException failure) {
            throw new UnavailableException("ai-gateway unreachable: " + failure.getMessage(), null, failure);
        }
    }

    private JsonNode postJson(String path, Map<String, Object> body) {
        try {
            String raw = ai.post()
                    .uri(path)
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(String.class);
            if (raw == null || raw.isBlank()) {
                throw new UnavailableException("ai-gateway returned an empty body", null, null);
            }
            return JSON.readTree(raw);
        } catch (RestClientResponseException failure) {
            throw mapError(failure);
        } catch (RestClientException | JacksonException failure) {
            throw new UnavailableException("ai-gateway unreachable: " + failure.getMessage(), null, failure);
        }
    }

    private static RuntimeException mapError(RestClientResponseException failure) {
        int status = failure.getStatusCode().value();
        Duration retry = retryAfter(
                failure.getResponseHeaders() == null
                        ? null
                        : failure.getResponseHeaders().getFirst("Retry-After"));
        String type = problemType(failure.getResponseBodyAsString());
        if (status == 429 || "ai-quota-exhausted".equals(type)) {
            return new QuotaExhaustedException(status + " " + type, retry);
        }
        return new UnavailableException(status + " " + type, retry, failure);
    }

    private static @Nullable Duration retryAfter(@Nullable String header) {
        if (header == null || !header.matches("\\d+")) {
            return null;
        }
        return Duration.ofSeconds(Long.parseLong(header));
    }

    private static String problemType(@Nullable String body) {
        if (body == null || body.isBlank()) {
            return "ai-unavailable";
        }
        try {
            JsonNode type = JSON.readTree(body).path("type");
            if (type.isString()) {
                String value = type.asString();
                int slash = value.lastIndexOf('/');
                return slash < 0 ? value : value.substring(slash + 1);
            }
        } catch (JacksonException ignored) {
            // fall through
        }
        return "ai-unavailable";
    }
}
