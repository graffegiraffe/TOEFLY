package com.toefly.contentfactory.config;

import com.toefly.contentfactory.application.port.in.RunGenerationUseCase;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * The generation worker (docs/12, stage 9, decision 1): one replica at a time takes the next due job and advances it
 * by one slot attempt; a busy tick continues at once.
 */
@Component
class FactoryJobs {

    static final int MAX_STEPS_PER_TICK = 20;

    private final RunGenerationUseCase generation;
    private final FactoryProperties properties;

    FactoryJobs(RunGenerationUseCase generation, FactoryProperties properties) {
        this.generation = generation;
        this.properties = properties;
    }

    @Scheduled(fixedDelayString = "${toefly.factory.jobs.interval:PT10S}")
    @SchedulerLock(name = "content-factory-generation", lockAtMostFor = "PT15M")
    void generate() {
        if (!properties.jobs().enabled()) {
            return;
        }
        for (int step = 0; step < MAX_STEPS_PER_TICK && generation.runNext(); step++) {
            // one slot attempt per step
        }
    }
}
