package com.toefly.mockexam.config;

import com.toefly.mockexam.application.port.in.ExamJobsUseCase;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Server-side module deadlines (INV-EXM-02): expired modules are submitted with the answers accepted so far; sessions
 * left for 24 hours become ABANDONED (docs/12 stage 7, decision 1). The form catalogue is synced at start-up.
 */
@Component
class MockexamJobs {

    private static final Logger log = LoggerFactory.getLogger(MockexamJobs.class);

    private final ExamJobsUseCase jobs;
    private final MockexamProperties properties;

    MockexamJobs(ExamJobsUseCase jobs, MockexamProperties properties) {
        this.jobs = jobs;
        this.properties = properties;
    }

    @EventListener(ApplicationReadyEvent.class)
    void syncForms() {
        jobs.syncForms();
    }

    @Scheduled(fixedDelayString = "${toefly.mockexam.jobs.expiry-interval:PT5S}")
    @SchedulerLock(name = "mockexam-expired-modules", lockAtMostFor = "PT2M")
    void submitExpiredModules() {
        if (!properties.jobs().enabled()) {
            return;
        }
        int submitted = jobs.submitExpiredModules();
        if (submitted > 0) {
            log.info("Submitted {} expired exam modules", submitted);
        }
    }

    @Scheduled(fixedDelayString = "${toefly.mockexam.jobs.stale-interval:PT10M}")
    @SchedulerLock(name = "mockexam-stale-sessions", lockAtMostFor = "PT5M")
    void abandonStaleSessions() {
        if (!properties.jobs().enabled()) {
            return;
        }
        int abandoned = jobs.abandonStaleSessions();
        if (abandoned > 0) {
            log.info("Abandoned {} exam sessions left for 24 hours", abandoned);
        }
    }
}
