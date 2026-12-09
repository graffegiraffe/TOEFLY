package com.toefly.contentfactory.application.service;

import com.toefly.contentfactory.application.port.in.AcceptGenerationUseCase;
import com.toefly.contentfactory.application.port.out.GenerationJobRepository;
import com.toefly.contentfactory.domain.job.GenerationJob;
import com.toefly.contentfactory.domain.job.GenerationRequest;
import java.time.Clock;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Accepts commands; INV-FAC-02: a repeated {@code requestId} returns the job it created. */
@Service
public class GenerationIntake implements AcceptGenerationUseCase {

    private static final Logger log = LoggerFactory.getLogger(GenerationIntake.class);

    private final GenerationJobRepository jobs;
    private final Clock clock;

    public GenerationIntake(GenerationJobRepository jobs, Clock clock) {
        this.jobs = jobs;
        this.clock = clock;
    }

    @Override
    @Transactional
    public GenerationJob accept(GenerationRequest request) {
        var existing = jobs.findByRequestId(request.requestId());
        if (existing.isPresent()) {
            return existing.get();
        }
        GenerationJob job = GenerationJob.accept(UUID.randomUUID(), request, clock.instant());
        if (!jobs.insert(job)) {
            return jobs.findByRequestId(request.requestId()).orElseThrow();
        }
        log.info(
                "Accepted generation job {} for request {}: {} × {} from {}",
                job.id(),
                request.requestId(),
                request.count(),
                request.taskType(),
                request.origin());
        return job;
    }
}
