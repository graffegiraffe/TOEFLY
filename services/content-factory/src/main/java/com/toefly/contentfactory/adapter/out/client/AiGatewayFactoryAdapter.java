package com.toefly.contentfactory.adapter.out.client;

import com.toefly.contentfactory.application.port.out.AiUnavailableException;
import com.toefly.contentfactory.application.port.out.ItemGeneratorPort;
import com.toefly.contentfactory.application.port.out.ItemValidatorPort;
import com.toefly.contentfactory.application.port.out.SolverPort;
import com.toefly.contentfactory.domain.policy.ValidatorVerdict;
import com.toefly.contentfactory.domain.solver.SolverAnswer;
import com.toefly.contentfactory.domain.solver.SolverQuestion;
import com.toefly.contentfactory.domain.solver.SolverTask;
import com.toefly.contentfactory.domain.task.TaskType;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Generator, solver and validator through {@code POST /internal/v1/ai/chat/completions} of ai-gateway (docs/05
 * §9.3.8): background group (90 s read timeout), {@code maxWaitMs} 30 s, priority {@code BACKGROUND}. The examples
 * of the bank are trusted data of content-service; the set under check is passed as JSON text.
 */
public class AiGatewayFactoryAdapter implements ItemGeneratorPort, SolverPort, ItemValidatorPort {

    static final String COMPLETIONS = "/internal/v1/ai/chat/completions";
    static final long MAX_WAIT_MS = 30_000;
    static final int MAX_EXAMPLE_CHARS = 3_500;

    private final RestClient ai;
    private final JsonMapper json;
    private final Prompts prompts;

    /** Keys of the prompts in the registry (docs/08 §8.9). */
    public record Prompts(String solve, String validate) {}

    public AiGatewayFactoryAdapter(RestClient ai, JsonMapper json, Prompts prompts) {
        this.ai = ai;
        this.json = json;
        this.prompts = prompts;
    }

    @Override
    public Generated generate(Call call) {
        Map<String, Object> variables = new LinkedHashMap<>();
        variables.put("targetCefr", call.targetCefr().name());
        variables.put("targetDifficulty", call.targetDifficulty());
        variables.put("topicArea", call.topicArea() == null ? "any academic or campus topic" : call.topicArea());
        variables.put("skillFocus", call.skillFocus().isEmpty() ? "none" : String.join(", ", call.skillFocus()));
        variables.put("examples", examples(call.examples()));
        variables.put("avoidTopics", call.avoidTopics().isEmpty() ? "none" : String.join("; ", call.avoidTopics()));
        variables.put("seed", call.seed());
        variables.put("feedback", call.feedback() == null ? "none" : call.feedback());
        JsonNode response = call("ITEM_GENERATION", call.taskType().promptKey(), variables, null, "NONE");
        @SuppressWarnings("unchecked")
        Map<String, Object> draft = json.convertValue(response.path("output"), LinkedHashMap.class);
        JsonNode stamp = response.path("aiStamp");
        List<String> flags = new ArrayList<>();
        response.path("integrityFlags").forEach(flag -> flags.add(flag.asString()));
        return new Generated(
                draft,
                stamp.path("model").asString("unknown"),
                call.taskType().promptKey() + "@" + stamp.path("promptVersion").asString("?"),
                stamp.path("aiCallId").asString(""),
                flags);
    }

    @Override
    public Solved solve(SolverTask task, String generatorModel, @Nullable String modelOverride) {
        Map<String, Object> variables = new LinkedHashMap<>();
        variables.put("kind", task.kind().name());
        variables.put("material", task.material());
        variables.put("questions", questions(task.questions()));
        variables.put("generatorModel", generatorModel);
        JsonNode response = call("ITEM_SOLVING", prompts.solve(), variables, modelOverride, "READ_WRITE");
        List<SolverAnswer> answers = new ArrayList<>();
        for (JsonNode a : response.path("output").path("answers")) {
            List<String> plausible = new ArrayList<>();
            a.path("otherPlausible").forEach(p -> plausible.add(p.asString()));
            answers.add(new SolverAnswer(
                    a.path("ordinal").asInt(),
                    a.path("answer").asString(""),
                    a.path("confidence").asDouble(0),
                    plausible));
        }
        return new Solved(answers, response.path("aiStamp").path("model").asString("unknown"));
    }

    @Override
    public Validated validate(TaskType type, Map<String, Object> payload, String generatorModel) {
        Map<String, Object> variables = new LinkedHashMap<>();
        variables.put("taskType", type.name());
        variables.put("set", json.writeValueAsString(payload));
        variables.put("generatorModel", generatorModel);
        JsonNode response = call("ITEM_VALIDATION", prompts.validate(), variables, null, "READ_WRITE");
        JsonNode out = response.path("output");
        List<Issue> issues = new ArrayList<>();
        for (JsonNode i : out.path("issues")) {
            issues.add(new Issue(
                    i.path("type").asString(""),
                    i.path("where").asString(""),
                    i.path("detail").asString("")));
        }
        ValidatorVerdict verdict;
        try {
            verdict =
                    ValidatorVerdict.valueOf(out.path("verdict").asString("FIX").toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException unknown) {
            verdict = ValidatorVerdict.FIX;
        }
        return new Validated(
                verdict, issues, response.path("aiStamp").path("model").asString("unknown"));
    }

    /** Few-shot payloads as {@code <example>} blocks, long stimuli cut (docs/08 §8.5: ≤ 1500 tokens in all). */
    String examples(List<Map<String, Object>> payloads) {
        if (payloads.isEmpty()) {
            return "(no examples available)";
        }
        StringBuilder out = new StringBuilder();
        int n = 1;
        for (Map<String, Object> payload : payloads) {
            String text = json.writeValueAsString(withoutAudioUrls(payload));
            if (text.length() > MAX_EXAMPLE_CHARS) {
                text = text.substring(0, MAX_EXAMPLE_CHARS) + " …(cut)";
            }
            out.append("<example n=\"").append(n++).append("\">\n").append(text).append("\n</example>\n");
        }
        return out.toString().strip();
    }

    @SuppressWarnings("unchecked")
    static Object withoutAudioUrls(Object node) {
        if (node instanceof Map<?, ?> map) {
            Map<String, Object> out = new LinkedHashMap<>();
            map.forEach((k, v) -> {
                if (!"url".equals(k) && !"ttsFallbackKey".equals(k)) {
                    out.put(String.valueOf(k), v == null ? null : withoutAudioUrls(v));
                }
            });
            return out;
        }
        if (node instanceof List<?> list) {
            return list.stream()
                    .map(v -> v == null ? null : withoutAudioUrls(v))
                    .toList();
        }
        return node;
    }

    String questions(List<SolverQuestion> questions) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (SolverQuestion q : questions) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("ordinal", q.ordinal());
            item.put("question", q.prompt());
            if (!q.options().isEmpty()) {
                item.put("options", q.options());
            }
            out.add(item);
        }
        return json.writeValueAsString(out);
    }

    private JsonNode call(
            String useCase,
            String promptKey,
            Map<String, Object> variables,
            @Nullable String modelOverride,
            String cachePolicy) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("useCase", useCase);
        body.put("promptKey", promptKey);
        body.put("variables", variables);
        body.put("userId", null);
        body.put("feature", "content-factory");
        body.put("priority", "BACKGROUND");
        body.put("maxWaitMs", MAX_WAIT_MS);
        body.put("cachePolicy", cachePolicy);
        if (modelOverride != null) {
            body.put("modelOverride", modelOverride);
        }
        JsonNode response;
        try {
            String raw = ai.post()
                    .uri(COMPLETIONS)
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(String.class);
            response = raw == null || raw.isBlank() ? null : json.readTree(raw);
        } catch (RestClientResponseException failure) {
            int status = failure.getStatusCode().value();
            boolean permanent = status >= 400 && status < 500 && status != 429 && status != 404;
            throw new AiUnavailableException(
                    "ai-gateway answered " + status + " to " + promptKey + ": " + problem(failure),
                    retryAfter(failure.getResponseHeaders()),
                    permanent,
                    failure);
        } catch (RestClientException | JacksonException failure) {
            throw new AiUnavailableException("ai-gateway unreachable: " + failure.getMessage(), null, false, failure);
        }
        if (response == null || !response.path("output").isObject()) {
            throw new AiUnavailableException(
                    "ai-gateway returned no structured output for " + promptKey, null, true, null);
        }
        return response;
    }

    private String problem(RestClientResponseException failure) {
        try {
            JsonNode problem = json.readTree(failure.getResponseBodyAsString());
            return problem.path("code").asString(problem.path("title").asString(""));
        } catch (RuntimeException notJson) {
            return "";
        }
    }

    static @Nullable Duration retryAfter(@Nullable HttpHeaders headers) {
        if (headers == null || headers.getFirst(HttpHeaders.RETRY_AFTER) == null) {
            return null;
        }
        try {
            return Duration.ofSeconds(
                    Long.parseLong(headers.getFirst(HttpHeaders.RETRY_AFTER).strip()));
        } catch (NumberFormatException notSeconds) {
            return null;
        }
    }
}
