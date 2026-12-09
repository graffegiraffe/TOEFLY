package com.toefly.contentfactory.application.service;

import com.toefly.contentfactory.application.port.in.RunGenerationUseCase;
import com.toefly.contentfactory.application.port.out.AiUnavailableException;
import com.toefly.contentfactory.application.port.out.ContentCatalogPort;
import com.toefly.contentfactory.application.port.out.DraftStorePort;
import com.toefly.contentfactory.application.port.out.GeneratedSetPublisherPort;
import com.toefly.contentfactory.application.port.out.GeneratedSetPublisherPort.GeneratedSet;
import com.toefly.contentfactory.application.port.out.GenerationJobRepository;
import com.toefly.contentfactory.application.port.out.ItemGeneratorPort;
import com.toefly.contentfactory.application.port.out.ItemValidatorPort;
import com.toefly.contentfactory.application.port.out.PayloadSchemaPort;
import com.toefly.contentfactory.application.port.out.SolverPort;
import com.toefly.contentfactory.application.port.out.TaskProfilePort;
import com.toefly.contentfactory.application.port.out.ValidationReportRepository;
import com.toefly.contentfactory.domain.difficulty.DifficultyEstimate;
import com.toefly.contentfactory.domain.difficulty.DifficultyEstimator;
import com.toefly.contentfactory.domain.draft.AssembledSet;
import com.toefly.contentfactory.domain.draft.DraftException;
import com.toefly.contentfactory.domain.draft.PayloadAssembler;
import com.toefly.contentfactory.domain.job.GenerationJob;
import com.toefly.contentfactory.domain.job.GenerationJobStatus;
import com.toefly.contentfactory.domain.job.GenerationRequest;
import com.toefly.contentfactory.domain.job.Slot;
import com.toefly.contentfactory.domain.job.SlotStatus;
import com.toefly.contentfactory.domain.policy.GuardOutcome;
import com.toefly.contentfactory.domain.policy.RecommendedStatus;
import com.toefly.contentfactory.domain.policy.StatusPolicy;
import com.toefly.contentfactory.domain.policy.Trust;
import com.toefly.contentfactory.domain.policy.ValidatorVerdict;
import com.toefly.contentfactory.domain.report.ReportVerdict;
import com.toefly.contentfactory.domain.report.StageResult;
import com.toefly.contentfactory.domain.report.ValidationReport;
import com.toefly.contentfactory.domain.rules.EtsRuleValidator;
import com.toefly.contentfactory.domain.rules.Features;
import com.toefly.contentfactory.domain.rules.RuleReport;
import com.toefly.contentfactory.domain.rules.TaskProfile;
import com.toefly.contentfactory.domain.rules.Violation;
import com.toefly.contentfactory.domain.similarity.Overlap;
import com.toefly.contentfactory.domain.similarity.Similarity;
import com.toefly.contentfactory.domain.solver.SolverAnswer;
import com.toefly.contentfactory.domain.solver.SolverCheck;
import com.toefly.contentfactory.domain.solver.SolverQuestion;
import com.toefly.contentfactory.domain.solver.SolverReport;
import com.toefly.contentfactory.domain.solver.SolverResult;
import com.toefly.contentfactory.domain.solver.SolverTask;
import com.toefly.contentfactory.domain.solver.SolverVerdict;
import com.toefly.contentfactory.domain.task.Cefr;
import com.toefly.contentfactory.domain.task.TaskType;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * The stages of docs/08-content-pipeline.md §8.3 for one attempt of one slot, cheap and deterministic first:
 * generation, payload assembly with the schema and the ETS rules, duplicates, the output guard, the blind solver, the
 * LLM validator, the difficulty estimate and publication through the outbox. A failed attempt goes back to the
 * generator with its violations; an unavailable AI postpones the job without spending an attempt.
 */
@Service
public class GenerationPipeline implements RunGenerationUseCase {

    private static final Logger log = LoggerFactory.getLogger(GenerationPipeline.class);

    static final String RULES_VERSION = "1.0.0";
    static final String GUARD_MODEL = "llama-guard3:1b";
    static final int SHORT_FEW_SHOT = 3;

    private final GenerationJobRepository jobs;
    private final ValidationReportRepository reports;
    private final ItemGeneratorPort generator;
    private final SolverPort solver;
    private final ItemValidatorPort validator;
    private final ContentCatalogPort catalog;
    private final DraftStorePort drafts;
    private final GeneratedSetPublisherPort publisher;
    private final TaskProfilePort profiles;
    private final PayloadSchemaPort schemas;
    private final FactorySettings settings;
    private final Transactions transactions;
    private final Clock clock;

    public GenerationPipeline(
            GenerationJobRepository jobs,
            ValidationReportRepository reports,
            ItemGeneratorPort generator,
            SolverPort solver,
            ItemValidatorPort validator,
            ContentCatalogPort catalog,
            DraftStorePort drafts,
            GeneratedSetPublisherPort publisher,
            TaskProfilePort profiles,
            PayloadSchemaPort schemas,
            FactorySettings settings,
            Transactions transactions,
            Clock clock) {
        this.jobs = jobs;
        this.reports = reports;
        this.generator = generator;
        this.solver = solver;
        this.validator = validator;
        this.catalog = catalog;
        this.drafts = drafts;
        this.publisher = publisher;
        this.profiles = profiles;
        this.schemas = schemas;
        this.settings = settings;
        this.transactions = transactions;
        this.clock = clock;
    }

    @Override
    public boolean runNext() {
        Optional<GenerationJob> due = transactions.once(() -> jobs.nextDue(clock.instant()));
        if (due.isEmpty()) {
            return false;
        }
        GenerationJob job = due.get();
        Optional<Slot> slot = job.nextSlot();
        if (slot.isEmpty()) {
            save(job.withSlot(job.slots().getLast(), null, null, clock.instant()));
            return true;
        }
        try {
            attempt(job, slot.get());
        } catch (AiUnavailableException unavailable) {
            Instant now = clock.instant();
            Instant until =
                    now.plus(unavailable.retryAfter() == null ? settings.retryDelay() : unavailable.retryAfter());
            log.warn("Generation job {} waits until {}: {}", job.id(), until, unavailable.getMessage());
            save(job.postponed(unavailable.getMessage(), until, now));
        }
        return true;
    }

    /** Context of one attempt; collects the stages of its report. */
    private final class Attempt {
        final GenerationJob job;
        final Slot slot;
        final GenerationRequest request;
        final TaskProfile profile;
        final Cefr cefr;
        final double bTarget;
        final List<StageResult> stages = new ArrayList<>();
        final UUID reportId = UUID.randomUUID();
        Map<String, Object> draft = Map.of();
        Map<String, Object> payload = Map.of();

        @Nullable
        String model;

        @Nullable
        String promptVersion;

        Attempt(GenerationJob job, Slot slot) {
            this.job = job;
            this.slot = slot;
            this.request = job.request();
            this.profile = profiles.profile(request.taskType());
            this.cefr = targetCefr(request);
            this.bTarget = DifficultyEstimator.bTarget(request.targetDifficulty(), cefr);
        }

        void stage(String name, boolean passed, Map<String, Object> details) {
            stages.add(new StageResult(name, passed, details));
        }

        GenerationJob stageOf(GenerationJobStatus status) {
            GenerationJob next = job.inStage(status, clock.instant());
            save(next);
            return next;
        }

        ValidationReport report(
                ReportVerdict verdict,
                @Nullable Double agreement,
                @Nullable Double difficultyB,
                @Nullable RecommendedStatus status) {
            return new ValidationReport(
                    reportId,
                    job.id(),
                    slot.number(),
                    slot.attempts() + 1,
                    stages,
                    agreement,
                    difficultyB,
                    "TEXT_METRICS",
                    verdict,
                    status == null ? null : status.name(),
                    model,
                    draft,
                    payload,
                    clock.instant());
        }
    }

    void attempt(GenerationJob job, Slot slot) {
        Attempt a = new Attempt(job, slot);
        try {
            run(a);
        } catch (AiUnavailableException failure) {
            if (!failure.permanent()) {
                // The kept draft (if the generation got through) waits for the next run of the slot.
                throw failure;
            }
            // The answer broke the output schema or the prompt was refused: the attempt is spent (docs/05 §9.3.8).
            a.stage("AI", false, Map.of("error", String.valueOf(failure.getMessage())));
            fail(a, List.of("The previous answer was not usable: " + failure.getMessage()), false);
        }
        transactions.run(() -> drafts.drop(job.id(), slot.number()));
    }

    private void run(Attempt a) {
        GenerationJob job = a.job;
        Slot slot = a.slot;
        TaskType type = a.request.taskType();
        long seed = slot.attemptSeed();

        // PLANNING: few-shot sets, topics to avoid, the seed.
        a.stageOf(GenerationJobStatus.PLANNING);
        int fewShot = shortType(type) ? SHORT_FEW_SHOT : settings.examples();
        List<ContentCatalogPort.Example> examples = catalog.examples(type, a.bTarget, a.request.topicArea(), fewShot);
        List<String> avoid = new ArrayList<>(transactions.once(() -> jobs.recentTopics(type, settings.avoidTopics())));
        job.slots().stream()
                .map(Slot::topic)
                .filter(t -> t != null && !avoid.contains(t))
                .forEach(avoid::add);
        a.stage(
                "PLANNING",
                true,
                Map.of(
                        "seed",
                        seed,
                        "fewShotItemSetIds",
                        examples.stream().map(e -> e.itemSetId().toString()).toList(),
                        "targetCefr",
                        a.cefr.name(),
                        "bTarget",
                        a.bTarget));

        // GENERATING, or the draft an unavailable solver or validator left for this attempt.
        a.stageOf(GenerationJobStatus.GENERATING);
        int attemptNo = slot.attempts() + 1;
        Optional<ItemGeneratorPort.Generated> kept =
                transactions.once(() -> drafts.kept(job.id(), slot.number(), attemptNo));
        ItemGeneratorPort.Generated generated;
        if (kept.isPresent()) {
            generated = kept.get();
        } else {
            generated = generator.generate(new ItemGeneratorPort.Call(
                    type,
                    a.cefr,
                    DifficultyEstimator.difficultyOf(a.bTarget),
                    a.request.topicArea(),
                    a.request.skillFocus(),
                    examples.stream().map(ContentCatalogPort.Example::payload).toList(),
                    avoid,
                    seed,
                    slot.feedback()));
            ItemGeneratorPort.Generated fresh = generated;
            transactions.run(() -> drafts.keep(job.id(), slot.number(), attemptNo, fresh));
        }
        a.draft = generated.draft();
        a.model = generated.model();
        a.promptVersion = generated.promptVersion();
        a.stage(
                "GENERATING",
                true,
                Map.of(
                        "model",
                        generated.model(),
                        "promptVersion",
                        generated.promptVersion(),
                        "aiCallId",
                        generated.aiCallId(),
                        "resumed",
                        kept.isPresent()));

        // GUARD (the output guard ran inside the generation call, policy GENERATED_CONTENT).
        GuardOutcome guard = generated.integrityFlags().contains("UNSAFE_CONTENT")
                ? GuardOutcome.UNSAFE
                : generated.integrityFlags().contains("GUARD_UNAVAILABLE")
                        ? GuardOutcome.UNAVAILABLE
                        : GuardOutcome.SAFE;
        if (guard == GuardOutcome.UNSAFE) {
            a.stage("GUARD", false, Map.of("outcome", guard.name(), "flags", generated.integrityFlags()));
            reject(a, "The generated text was flagged by the content guard.");
            return;
        }

        // RULE_CHECK: payload, schema, ETS rules, profile.
        a.stageOf(GenerationJobStatus.RULE_CHECK);
        AssembledSet set;
        try {
            set = PayloadAssembler.assemble(type, a.draft, seed);
        } catch (DraftException broken) {
            a.stage("RULE_CHECK", false, Map.of("assembly", broken.problems()));
            fail(a, broken.problems(), false);
            return;
        }
        a.payload = set.payload();
        List<String> schemaViolations = schemas.violations(type, set.payload());
        RuleReport rules = EtsRuleValidator.check(set, a.profile);
        a.stage(
                "RULE_CHECK",
                schemaViolations.isEmpty() && rules.passed(),
                Map.of(
                        "schema", schemaViolations,
                        "violations",
                                rules.violations().stream()
                                        .map(GenerationPipeline::violation)
                                        .toList(),
                        "features", rules.features(),
                        "z", rules.z(),
                        "profile", a.profile.version()));
        if (!schemaViolations.isEmpty() || !rules.passed()) {
            List<String> feedback = new ArrayList<>(schemaViolations);
            rules.failures().forEach(v -> feedback.add(v.detail()));
            fail(a, feedback, false);
            return;
        }

        // DEDUP: the bank (content-service) and the other slots of this job.
        a.stageOf(GenerationJobStatus.DEDUP);
        Similarity similarity = catalog.similarity(type, set.stimulusText());
        for (String other : publishedTexts(job, type)) {
            similarity = similarity.worst(Overlap.of(set.stimulusText(), other));
        }
        boolean duplicate = similarity.duplicate();
        a.stage("DEDUP", !duplicate, similarityDetails(similarity));
        if (duplicate) {
            fail(a, List.of("The text is too close to an existing set; choose a different topic and wording."), false);
            return;
        }
        a.stage("GUARD", guard == GuardOutcome.SAFE, Map.of("outcome", guard.name(), "model", GUARD_MODEL));

        // SOLVING
        SolverReport solved = null;
        if (!type.open()) {
            a.stageOf(GenerationJobStatus.SOLVING);
            solved = solve(set, seed, generated.model());
            a.stage(
                    "SOLVING",
                    solved.verdict() != SolverVerdict.REJECTED_KEY,
                    Map.of(
                            "verdict", solved.verdict().name(),
                            "agreement", solved.agreement(),
                            "items",
                                    solved.results().stream()
                                            .map(GenerationPipeline::solverLine)
                                            .toList()));
            if (solved.verdict() == SolverVerdict.REJECTED_KEY) {
                List<String> feedback = solved.results().stream()
                        .filter(r -> r.verdict() == SolverVerdict.REJECTED_KEY)
                        .map(r -> "Two independent solvers chose \"" + r.answer() + "\" for item " + r.itemOrdinal()
                                + "; make the key unambiguous.")
                        .toList();
                fail(a, feedback, false);
                return;
            }
        }

        // VALIDATING
        a.stageOf(GenerationJobStatus.VALIDATING);
        ItemValidatorPort.Validated validated = validator.validate(type, set.payload(), generated.model());
        a.stage(
                "VALIDATING",
                validated.verdict() == ValidatorVerdict.PASS,
                Map.of(
                        "verdict", validated.verdict().name(),
                        "model", validated.model(),
                        "issues",
                                validated.issues().stream()
                                        .map(i -> Map.of("type", i.type(), "where", i.where(), "detail", i.detail()))
                                        .toList()));
        boolean lastAttempt = slot.attempts() + 1 >= Slot.MAX_ATTEMPTS;
        if (validated.verdict() == ValidatorVerdict.REJECT
                || (validated.verdict() == ValidatorVerdict.FIX && !lastAttempt)) {
            List<String> feedback = validated.issues().stream()
                    .map(i -> i.type() + " at " + i.where() + ": " + i.detail())
                    .toList();
            fail(
                    a,
                    feedback.isEmpty() ? List.of("The validator rejected the set.") : feedback,
                    validated.verdict() == ValidatorVerdict.FIX);
            return;
        }

        // CALIBRATING
        a.stageOf(GenerationJobStatus.CALIBRATING);
        DifficultyEstimate difficulty = DifficultyEstimator.estimate(set, a.profile, a.cefr, a.bTarget);
        a.stage(
                "CALIBRATING",
                true,
                Map.of(
                        "bTarget", difficulty.bTarget(),
                        "bText", difficulty.bText(),
                        "b", difficulty.meanB(),
                        "cefrEstimate", difficulty.cefrEstimate().name(),
                        "itemB",
                                difficulty.itemB().entrySet().stream()
                                        .collect(Collectors.toMap(
                                                e -> String.valueOf(e.getKey()), Map.Entry::getValue))));

        // PUBLISHING
        StatusPolicy.Decision decision = StatusPolicy.decide(new StatusPolicy.Inputs(
                rules.warnings(),
                guard,
                solved == null ? null : solved.verdict(),
                validated.verdict(),
                slot.fixed() || validated.verdict() == ValidatorVerdict.FIX,
                similarity,
                difficulty.cefrEstimate().stepsFrom(a.cefr),
                rules.maxAbsZ(),
                Math.abs(difficulty.bText() - difficulty.bTarget()),
                type.spoken(),
                false,
                Trust.CANARY));
        a.stage(
                "PUBLISHING",
                true,
                Map.of("recommendedStatus", decision.status().name(), "reasons", decision.reasons()));
        UUID itemSetId = Slot.itemSetId(a.request.requestId(), slot.number());
        Map<String, Object> generation =
                generation(a, examples, set, rules, similarity, solved, difficulty, decision, seed);
        GeneratedSet out = new GeneratedSet(
                a.request.requestId(),
                job.id(),
                slot.number(),
                a.request.origin(),
                itemSetId,
                set,
                a.cefr,
                difficulty,
                decision.status(),
                generated.promptVersion(),
                generated.model(),
                generation);
        ValidationReport report = a.report(
                decision.status() == RecommendedStatus.APPROVED ? ReportVerdict.PASS : ReportVerdict.WARN,
                solved == null ? null : solved.agreement(),
                difficulty.meanB(),
                decision.status());
        transactions.run(() -> {
            reports.save(report);
            publisher.itemSetGenerated(out);
            jobs.save(currentJob(job)
                    .withSlot(
                            slot.published(itemSetId, report.id(), set.topic()),
                            a.promptVersion,
                            a.model,
                            clock.instant()));
        });
        log.info(
                "Generation job {} slot {} published set {} ({}, {})",
                job.id(),
                slot.number(),
                itemSetId,
                type,
                decision.status());
    }

    private SolverReport solve(AssembledSet set, long seed, String generatorModel) {
        SolverTask task = SolverCheck.task(set, seed);
        SolverPort.Solved first = solver.solve(task, generatorModel, null);
        Map<Integer, SolverAnswer> firstAnswers = byOrdinal(first.answers());
        List<SolverQuestion> doubtful = task.questions().stream()
                .filter(q -> SolverCheck.needsSecond(task.kind(), q, answerOf(firstAnswers, q)))
                .toList();
        Map<Integer, SolverAnswer> secondAnswers = Map.of();
        String secondModel = settings.secondSolverModel();
        boolean secondAllowed = secondModel != null
                && !secondModel.endsWith(":" + generatorModel)
                && !secondModel.endsWith(":" + first.model())
                && !secondModel.equals(first.model());
        if (!doubtful.isEmpty() && secondAllowed) {
            SolverPort.Solved second =
                    solver.solve(new SolverTask(task.kind(), task.material(), doubtful), generatorModel, secondModel);
            secondAnswers = byOrdinal(second.answers());
            secondModel = second.model();
        }
        List<SolverResult> results = new ArrayList<>();
        for (SolverQuestion question : task.questions()) {
            SolverAnswer answer = answerOf(firstAnswers, question);
            results.add(SolverCheck.judge(
                    task.kind(), question, first.model(), answer, secondModel, secondAnswers.get(question.ordinal())));
        }
        return new SolverReport(results);
    }

    private static SolverAnswer answerOf(Map<Integer, SolverAnswer> answers, SolverQuestion question) {
        return answers.getOrDefault(question.ordinal(), new SolverAnswer(question.ordinal(), "", 0, List.of()));
    }

    private static Map<Integer, SolverAnswer> byOrdinal(List<SolverAnswer> answers) {
        Map<Integer, SolverAnswer> out = new LinkedHashMap<>();
        answers.forEach(answer -> out.putIfAbsent(answer.ordinal(), answer));
        return out;
    }

    /** A failed attempt: the report keeps what was found, the slot gets the feedback or fails after three. */
    private void fail(Attempt a, List<String> feedback, boolean fixRequested) {
        ValidationReport report = a.report(ReportVerdict.FAIL, null, null, null);
        String text = String.join("\n", feedback.stream().limit(12).toList());
        transactions.run(() -> {
            reports.save(report);
            Slot next = a.slot.failed(report.id(), text, fixRequested);
            jobs.save(currentJob(a.job).withSlot(next, a.promptVersion, a.model, clock.instant()));
        });
        log.info(
                "Generation job {} slot {} attempt {} failed: {}",
                a.job.id(),
                a.slot.number(),
                a.slot.attempts() + 1,
                text.replace('\n', ' '));
    }

    private void reject(Attempt a, String reason) {
        ValidationReport report = a.report(ReportVerdict.FAIL, null, null, null);
        transactions.run(() -> {
            reports.save(report);
            jobs.save(currentJob(a.job)
                    .withSlot(a.slot.rejected(report.id(), reason), a.promptVersion, a.model, clock.instant()));
        });
        log.warn("Generation job {} slot {} rejected: {}", a.job.id(), a.slot.number(), reason);
    }

    /** The job as stored now (the stage was saved during the attempt). */
    private GenerationJob currentJob(GenerationJob job) {
        return jobs.findById(job.id()).orElse(job);
    }

    private List<String> publishedTexts(GenerationJob job, TaskType type) {
        List<String> texts = new ArrayList<>();
        for (Slot slot : job.slots()) {
            if (slot.status() == SlotStatus.PUBLISHED && slot.reportId() != null) {
                transactions
                        .once(() -> reports.findById(slot.reportId()))
                        .filter(r -> !r.payload().isEmpty())
                        .ifPresent(r -> texts.add(Features.stimulusText(type, r.payload())));
            }
        }
        return texts;
    }

    private void save(GenerationJob job) {
        transactions.run(() -> jobs.save(job));
    }

    static Cefr targetCefr(GenerationRequest request) {
        if (request.targetCefr() != null) {
            return request.targetCefr();
        }
        if (request.targetDifficulty() != null) {
            return Cefr.nearest(DifficultyEstimator.bTarget(request.targetDifficulty(), Cefr.B2));
        }
        return Cefr.B2;
    }

    static boolean shortType(TaskType type) {
        return type == TaskType.LISTEN_CHOOSE_RESPONSE
                || type == TaskType.BUILD_A_SENTENCE
                || type == TaskType.LISTEN_AND_REPEAT;
    }

    static Map<String, Object> violation(Violation v) {
        return Map.of("code", v.code(), "severity", v.severity().name(), "detail", v.detail());
    }

    static Map<String, Object> solverLine(SolverResult r) {
        Map<String, Object> line = new LinkedHashMap<>();
        line.put("itemOrdinal", r.itemOrdinal());
        line.put("model", r.model());
        line.put("answer", r.answer());
        line.put("confidence", r.confidence());
        line.put("otherPlausible", r.otherPlausible());
        line.put("agreed", r.agreed());
        if (r.secondAnswer() != null) {
            line.put("secondModel", r.secondModel());
            line.put("secondAnswer", r.secondAnswer());
        }
        line.put("verdict", r.verdict().name());
        return line;
    }

    static Map<String, Object> similarityDetails(Similarity s) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("maxCosine", s.maxCosine());
        details.put("maxNgramOverlap", s.maxNgramOverlap());
        details.put("longestCommonRunWords", s.longestCommonRunWords());
        return details;
    }

    /** The generation block of docs/08 §8.9, stored by content-service with the set. */
    private static Map<String, Object> generation(
            Attempt a,
            List<ContentCatalogPort.Example> examples,
            AssembledSet set,
            RuleReport rules,
            Similarity similarity,
            @Nullable SolverReport solved,
            DifficultyEstimate difficulty,
            StatusPolicy.Decision decision,
            long seed) {
        Map<String, Object> g = new LinkedHashMap<>();
        g.put("jobId", a.job.id().toString());
        g.put("requestId", a.request.requestId().toString());
        g.put("slot", a.slot.number());
        g.put("origin", a.request.origin().name());
        g.put("promptName", set.taskType().promptKey());
        g.put("promptVersion", a.promptVersion);
        g.put("model", a.model);
        g.put("seed", seed);
        g.put(
                "fewShotItemSetIds",
                examples.stream().map(e -> e.itemSetId().toString()).toList());
        g.put("fewShotTier", "EXTRACTED");
        g.put("validators", Map.of("etsRules", RULES_VERSION, "profiles", a.profile.version(), "guard", GUARD_MODEL));
        if (solved != null) {
            g.put(
                    "solver",
                    Map.of(
                            "model",
                                    solved.results().isEmpty()
                                            ? ""
                                            : solved.results().getFirst().model(),
                            "agreement", solved.verdict().name(),
                            "agreementShare", solved.agreement()));
        }
        Map<String, Object> metrics = new LinkedHashMap<>(rules.features());
        metrics.put("z", rules.z());
        g.put("metrics", metrics);
        g.put("similarity", similarityDetails(similarity));
        g.put(
                "difficulty",
                Map.of(
                        "bTarget", difficulty.bTarget(),
                        "bText", difficulty.bText(),
                        "cefrEstimate", difficulty.cefrEstimate().name(),
                        "basis", "TEXT_METRICS"));
        if (set.accent() != null) {
            g.put("accent", set.accent().name());
        }
        g.put("attempts", a.slot.attempts() + 1);
        g.put("recommendedStatus", decision.status().name());
        g.put("reasons", decision.reasons());
        g.put("trust", Trust.CANARY.name());
        g.put("reportId", a.reportId.toString());
        return g;
    }
}
