package com.toefly.planning.application.service;

import com.toefly.planning.application.port.out.Cause;
import com.toefly.planning.application.port.out.ItemSetCatalogPort;
import com.toefly.planning.application.port.out.ItemSetCatalogPort.CatalogEntry;
import com.toefly.planning.application.port.out.PendingGenerationPort;
import com.toefly.planning.application.port.out.PendingGenerationPort.PendingGeneration;
import com.toefly.planning.application.port.out.PendingGenerationPort.Status;
import com.toefly.planning.application.port.out.PlanningEventPublisherPort;
import com.toefly.planning.application.port.out.PlanningEventPublisherPort.GenerationCommand;
import com.toefly.planning.application.port.out.StudyPlanRepository;
import com.toefly.planning.application.port.out.WeekRepository;
import com.toefly.planning.domain.composition.SetSupply;
import com.toefly.planning.domain.plan.LearnerCalendar;
import com.toefly.planning.domain.week.TaskOrigin;
import com.toefly.planning.domain.week.TaskType;
import com.toefly.planning.domain.week.Week;
import com.toefly.planning.domain.week.WeekRuleException;
import com.toefly.planning.domain.week.WeekTask;
import com.toefly.planning.domain.week.WeekTaskKind;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Asks content-factory for the sets a week lacked and puts them into the week when content-service publishes them
 * (docs/12 stage 9, decision 12; docs/04 §2). The week is published without waiting: a generated set passes the
 * review of an administrator first (decision 10).
 */
@Component
public class GenerationRequests {

    private static final Logger log = LoggerFactory.getLogger(GenerationRequests.class);

    /** The exam types content-factory generates (docs/12 stage 9, decision 2). */
    static final Set<TaskType> GENERATED = EnumSet.of(
            TaskType.COMPLETE_THE_WORDS,
            TaskType.READ_DAILY_LIFE,
            TaskType.READ_ACADEMIC_PASSAGE,
            TaskType.LISTEN_CHOOSE_RESPONSE,
            TaskType.LISTEN_CONVERSATION,
            TaskType.LISTEN_ANNOUNCEMENT,
            TaskType.LISTEN_ACADEMIC_TALK,
            TaskType.BUILD_A_SENTENCE,
            TaskType.WRITE_EMAIL,
            TaskType.WRITE_ACADEMIC_DISCUSSION,
            TaskType.LISTEN_AND_REPEAT,
            TaskType.TAKE_AN_INTERVIEW);

    static final Duration WAIT = Duration.ofMinutes(15);
    static final String WHY = "A new set Toefly Tutor wrote for you";

    /** {@code toefly.planning.generation.*}. */
    public record Settings(boolean enabled, int dailyLimit, int maxPerRequest) {}

    private final PendingGenerationPort pending;
    private final ItemSetCatalogPort catalog;
    private final WeekRepository weeks;
    private final StudyPlanRepository plans;
    private final PlanningEventPublisherPort events;
    private final Settings settings;

    public GenerationRequests(
            PendingGenerationPort pending,
            ItemSetCatalogPort catalog,
            WeekRepository weeks,
            StudyPlanRepository plans,
            PlanningEventPublisherPort events,
            Settings settings) {
        this.pending = pending;
        this.catalog = catalog;
        this.weeks = weeks;
        this.plans = plans;
        this.events = events;
        this.settings = settings;
    }

    /** One request per type the week lacked; the request waits in {@code pending_generation}. */
    void request(Week week, SetSupply supply, Instant now) {
        if (!settings.enabled()) {
            return;
        }
        int today = pending.createdSince(now.minus(Duration.ofDays(1)));
        for (Map.Entry<TaskType, Integer> shortage : supply.shortages().entrySet()) {
            TaskType type = shortage.getKey();
            if (!GENERATED.contains(type) || shortage.getValue() <= 0 || pending.openExists(week.id(), type)) {
                continue;
            }
            if (today >= settings.dailyLimit()) {
                log.warn(
                        "Generation requests reached the daily limit of {}; week {} waits",
                        settings.dailyLimit(),
                        week.id());
                return;
            }
            int count = Math.min(settings.maxPerRequest(), shortage.getValue());
            double target = supply.target(type);
            UUID requestId = UUID.randomUUID();
            pending.insert(
                    new PendingGeneration(requestId, week.id(), week.userId(), type, count, 0, Status.OPEN, now, now));
            events.generationRequested(
                    new GenerationCommand(
                            requestId, week.id(), type, count, cefr(target), difficulty(target), now.plus(WAIT)),
                    Cause.none());
            today++;
            log.info("Week {} lacks {} fresh {} sets: generation request {}", week.id(), count, type, requestId);
        }
    }

    /**
     * A published set of a request: it goes into the week that waits for it. A closed week lets the request expire.
     *
     * @return whether a week took the set
     */
    boolean fill(UUID requestId, UUID itemSetId, Instant now) {
        Optional<PendingGeneration> found = pending.findOpen(requestId);
        if (found.isEmpty()) {
            return false;
        }
        PendingGeneration request = found.get();
        Optional<Week> week = weeks.findById(request.weekId());
        Optional<CatalogEntry> entry = catalog.find(itemSetId);
        if (week.isEmpty()
                || entry.isEmpty()
                || (!week.get().status().open() && !week.get().awaitingTutor())) {
            pending.save(request.expired(now));
            return false;
        }
        CatalogEntry set = entry.get();
        WeekTask task = WeekTask.pending(
                WeekTaskKind.ITEM_SET,
                request.taskType().section(),
                request.taskType(),
                itemSetId.toString(),
                CatalogSetSupply.title(set),
                set.estimatedMinutes(),
                TaskOrigin.AI,
                WHY,
                false);
        try {
            var plan = plans.findById(week.get().planId()).orElseThrow();
            week.get().fillGenerated(task, LearnerCalendar.today(now, plan.timezone()));
        } catch (WeekRuleException rule) {
            log.info("Week {} does not take generated set {}: {}", request.weekId(), itemSetId, rule.getMessage());
            pending.save(request.expired(now));
            return false;
        }
        weeks.update(week.get());
        pending.save(request.filledOne(now));
        log.info("Generated set {} filled week {} ({})", itemSetId, request.weekId(), request.taskType());
        return true;
    }

    /** The CEFR level nearest to {@code b} on the bank scale (docs/03 §7.5). */
    static String cefr(double b) {
        String[] levels = {"A2", "B1", "B2", "C1", "C2"};
        double[] centres = {-1.5, -0.5, 0.5, 1.5, 2.5};
        int best = 0;
        for (int i = 1; i < centres.length; i++) {
            if (Math.abs(centres[i] - b) < Math.abs(centres[best] - b)) {
                best = i;
            }
        }
        return levels[best];
    }

    /** {@code d = (b/3 + 1)/2}, the inverse of {@code bTarget = 3·(2d − 1)} (docs/08 §9.1). */
    static double difficulty(double b) {
        return Math.round(Math.max(0, Math.min(1, (b / 3 + 1) / 2)) * 100) / 100.0;
    }
}
