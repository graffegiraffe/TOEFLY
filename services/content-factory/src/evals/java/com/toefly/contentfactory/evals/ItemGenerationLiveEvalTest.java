package com.toefly.contentfactory.evals;

import static org.assertj.core.api.Assertions.assertThat;

import com.toefly.contentfactory.adapter.out.client.AiGatewayFactoryAdapter;
import com.toefly.contentfactory.adapter.out.profile.ClasspathProfileAdapter;
import com.toefly.contentfactory.adapter.out.schema.PayloadSchemaAdapter;
import com.toefly.contentfactory.application.port.out.ItemGeneratorPort;
import com.toefly.contentfactory.application.port.out.ItemValidatorPort;
import com.toefly.contentfactory.application.port.out.SolverPort;
import com.toefly.contentfactory.application.service.FactorySettings;
import com.toefly.contentfactory.application.service.GenerationIntake;
import com.toefly.contentfactory.application.service.GenerationPipeline;
import com.toefly.contentfactory.domain.job.GenerationJob;
import com.toefly.contentfactory.domain.job.GenerationOrigin;
import com.toefly.contentfactory.domain.job.GenerationPriority;
import com.toefly.contentfactory.domain.job.GenerationRequest;
import com.toefly.contentfactory.domain.job.Slot;
import com.toefly.contentfactory.domain.job.SlotStatus;
import com.toefly.contentfactory.domain.report.StageResult;
import com.toefly.contentfactory.domain.report.ValidationReport;
import com.toefly.contentfactory.domain.solver.SolverTask;
import com.toefly.contentfactory.domain.task.TaskType;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import tools.jackson.databind.JsonNode;

/**
 * Live run of the generation pipeline (docs/08 §8.3) on the stand: the real generator, guard, blind solvers and
 * validator through ai-gateway, the real few-shot examples and copy check of content-service, in-memory jobs. One set
 * of every type by default; {@code -Devals.types=A,B} and {@code -Devals.perType=n} change the sample. The report keeps
 * per-slot results, no texts; the generated sets go to {@code target/evals/generated-sets.jsonl} for the blind
 * discrimination (tools/blind-discrimination).
 */
@EnabledIfSystemProperty(named = "evals.live", matches = "true")
class ItemGenerationLiveEvalTest {

    @Test
    void generateASample() throws Exception {
        FactoryEvals live = new FactoryEvals();
        Counting ai = new Counting(live.ai());
        Clock clock = Clock.systemUTC();
        InMemory.Jobs jobs = new InMemory.Jobs();
        InMemory.Reports reports = new InMemory.Reports();
        InMemory.Published published = new InMemory.Published();
        GenerationIntake intake = new GenerationIntake(jobs, clock);
        GenerationPipeline pipeline = new GenerationPipeline(
                jobs,
                reports,
                ai,
                ai,
                ai,
                live.catalog(),
                new InMemory.Drafts(),
                published,
                new ClasspathProfileAdapter(),
                new PayloadSchemaAdapter(),
                new FactorySettings("GROQ:openai/gpt-oss-20b", 2, 50, Duration.ofMinutes(5)),
                InMemory.transactions(),
                clock);

        int perType = Integer.getInteger("evals.perType", 1);
        List<TaskType> types = types();
        Instant started = Instant.now();
        for (TaskType type : types) {
            intake.accept(new GenerationRequest(
                    UUID.randomUUID(),
                    GenerationOrigin.ADMIN,
                    GenerationPriority.URGENT,
                    type,
                    perType,
                    null,
                    null,
                    null,
                    List.of(),
                    "evals",
                    null));
        }
        // A busy provider postpones a job (AI_PROVIDER_UNAVAILABLE, Retry-After); wait for it like the worker would.
        Instant deadline = Instant.now().plus(Duration.ofMinutes(Long.getLong("evals.minutes", 90L)));
        while (Instant.now().isBefore(deadline)) {
            if (pipeline.runNext()) {
                System.out.println("ai calls so far: " + ai.calls.get());
                continue;
            }
            var open = jobs.byId.values().stream()
                    .filter(job -> !InMemory.FINAL.contains(job.status()))
                    .map(GenerationJob::nextRunAt)
                    .min(Instant::compareTo);
            if (open.isEmpty()) {
                break;
            }
            Thread.sleep(Math.max(1_000, Duration.between(Instant.now(), open.get()).toMillis() + 500));
        }

        List<Map<String, Object>> cases = new ArrayList<>();
        for (GenerationJob job : jobs.byId.values()) {
            for (Slot slot : job.slots()) {
                cases.add(caseOf(job, slot, reports.all));
            }
        }
        List<JsonNode> nodes = cases.stream()
                .map(c -> (JsonNode) FactoryEvals.JSON.valueToTree(c))
                .toList();
        Map<String, Double> metrics = ItemGenerationMetrics.of(nodes);
        Map<String, Object> report = new LinkedHashMap<>();
        report.put("suite", "item-generation");
        report.put("runAt", started.toString());
        report.put("promptSha256", FactoryEvals.promptHashes());
        report.put("aiCalls", ai.calls.get());
        report.put("pacingMs", Counting.PACING_MS);
        report.put("metrics", metrics);
        report.put("misses", ItemGenerationMetrics.misses(metrics));
        report.put("cases", cases);
        Files.createDirectories(FactoryEvals.REPORTS);
        Files.writeString(FactoryEvals.REPORT, FactoryEvals.PRETTY.writeValueAsString(report) + "\n");

        Path sets = Path.of("target/evals/generated-sets.jsonl");
        Files.createDirectories(sets.getParent());
        StringBuilder lines = new StringBuilder();
        published.sets.forEach(set -> lines.append(FactoryEvals.JSON.writeValueAsString(Map.of(
                        "itemSetId", set.itemSetId().toString(),
                        "taskType", set.set().taskType().name(),
                        "topic", set.set().topic(),
                        "payload", set.set().payload())))
                .append('\n'));
        Files.writeString(sets, lines.toString());
        // The drafts of failed attempts stay local for debugging the prompts and the rules.
        StringBuilder failed = new StringBuilder();
        for (ValidationReport r : reports.all) {
            if (r.verdict().name().equals("FAIL")) {
                failed.append(FactoryEvals.JSON.writeValueAsString(Map.of(
                                "jobId", r.jobId().toString(),
                                "slot", r.slot(),
                                "attempt", r.attempt(),
                                "problems", problems(r),
                                "draft", r.draft())))
                        .append('\n');
            }
        }
        Files.writeString(sets.resolveSibling("failed-attempts.jsonl"), failed.toString());
        System.out.println("item-generation metrics " + metrics + " misses " + report.get("misses") + " ai calls "
                + ai.calls.get());
        assertThat(cases).isNotEmpty();
    }

    static List<TaskType> types() {
        String wanted = System.getProperty("evals.types", "");
        if (wanted.isBlank()) {
            return List.of(TaskType.values());
        }
        return Arrays.stream(wanted.split(",")).map(String::strip).map(TaskType::valueOf).toList();
    }

    static Map<String, Object> caseOf(GenerationJob job, Slot slot, List<ValidationReport> all) {
        List<ValidationReport> attempts = all.stream()
                .filter(r -> r.jobId().equals(job.id()) && r.slot() == slot.number())
                .sorted(Comparator.comparingInt(ValidationReport::attempt))
                .toList();
        Map<String, Object> c = new LinkedHashMap<>();
        c.put("id", job.request().taskType().name() + "#" + slot.number());
        c.put("taskType", job.request().taskType().name());
        c.put("slotStatus", slot.status().name());
        c.put("published", slot.status() == SlotStatus.PUBLISHED);
        c.put("jobStatus", job.status().name());
        c.put("lastError", job.lastError());
        List<Map<String, Object>> lines = new ArrayList<>();
        for (ValidationReport r : attempts) {
            Map<String, Object> line = new LinkedHashMap<>();
            line.put("attempt", r.attempt());
            line.put("verdict", r.verdict().name());
            line.put("model", r.model());
            line.put("failedStages", r.stages().stream()
                    .filter(s -> !s.passed())
                    .map(StageResult::stage)
                    .toList());
            line.put("problems", problems(r));
            line.put("solver", solver(r));
            line.put("validator", detail(r, "VALIDATING", "verdict"));
            line.put("difficultyB", r.difficultyB());
            line.put("recommendedStatus", r.recommendedStatus());
            lines.add(line);
        }
        c.put("attempts", lines);
        return c;
    }

    /** Codes of failed rules and schema or assembly problems, without generated text. */
    static List<String> problems(ValidationReport r) {
        List<String> problems = new ArrayList<>();
        for (StageResult stage : r.stages()) {
            JsonNode details = FactoryEvals.JSON.valueToTree(stage.details());
            details.path("violations").forEach(v -> problems.add(
                    v.path("severity").asString("") + " " + v.path("code").asString("")));
            details.path("schema").forEach(s -> problems.add("SCHEMA " + s.asString("")));
            details.path("assembly").forEach(s -> problems.add("ASSEMBLY " + s.asString("")));
            details.path("issues").forEach(i -> problems.add("VALIDATOR " + i.path("type").asString("")));
        }
        return problems;
    }

    static List<Map<String, Object>> solver(ValidationReport r) {
        List<Map<String, Object>> items = new ArrayList<>();
        for (StageResult stage : r.stages()) {
            if (stage.stage().equals("SOLVING")) {
                JsonNode details = FactoryEvals.JSON.valueToTree(stage.details());
                details.path("items").forEach(item -> {
                    Map<String, Object> line = new LinkedHashMap<>();
                    line.put("itemOrdinal", item.path("itemOrdinal").asInt());
                    line.put("agreed", item.path("agreed").asBoolean(false));
                    line.put("confidence", item.path("confidence").asDouble());
                    line.put("verdict", item.path("verdict").asString(""));
                    items.add(line);
                });
            }
        }
        return items;
    }

    static @Nullable String detail(ValidationReport r, String stage, String field) {
        return r.stages().stream()
                .filter(s -> s.stage().equals(stage))
                .map(s -> s.details().get(field))
                .filter(v -> v != null)
                .map(Object::toString)
                .findFirst()
                .orElse(null);
    }

    /** Counts the AI calls of the run (the guard runs inside the generation call). */
    static final class Counting implements ItemGeneratorPort, SolverPort, ItemValidatorPort {
        final AiGatewayFactoryAdapter delegate;
        static final long PACING_MS = Long.getLong("evals.pacingMs", 45_000L);
        final AtomicInteger calls = new AtomicInteger();
        long lastGeneration;

        Counting(AiGatewayFactoryAdapter delegate) {
            this.delegate = delegate;
        }

        @Override
        public Generated generate(Call call) {
            // Free Groq allows 8000 tokens a minute and a generation reserves about 7000, so back-to-back calls fall
            // back to a weaker model within the 30 s wait of a background caller; the worker's tick spaces them.
            long wait = lastGeneration + PACING_MS - System.currentTimeMillis();
            if (wait > 0) {
                try {
                    Thread.sleep(wait);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
            }
            lastGeneration = System.currentTimeMillis();
            calls.incrementAndGet();
            return delegate.generate(call);
        }

        @Override
        public Solved solve(SolverTask task, String generatorModel, @Nullable String modelOverride) {
            calls.incrementAndGet();
            return delegate.solve(task, generatorModel, modelOverride);
        }

        @Override
        public Validated validate(TaskType type, Map<String, Object> payload, String generatorModel) {
            calls.incrementAndGet();
            return delegate.validate(type, payload, generatorModel);
        }
    }
}
