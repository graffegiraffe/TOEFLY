package com.toefly.speech.config;

import com.toefly.speech.application.port.in.RecordingUseCase;
import java.time.Clock;
import java.time.Duration;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Deletes expired audio after 90 days and abandoned pending uploads (AC-31.05.1). */
@Component
@ConditionalOnProperty(
        prefix = "toefly.speech.retention",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = true)
class SpeechJobs {

    private static final Logger log = LoggerFactory.getLogger(SpeechJobs.class);
    private static final int BATCH = 100;

    private final RecordingUseCase recordings;
    private final Clock clock;

    SpeechJobs(RecordingUseCase recordings, Clock clock) {
        this.recordings = recordings;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${toefly.speech.retention.interval:PT1H}")
    @SchedulerLock(name = "speech-expire-recordings", lockAtLeastFor = "PT1M", lockAtMostFor = "PT30M")
    void expire() {
        int expired = recordings.expireDue(clock.instant(), BATCH);
        int abandoned = recordings.purgeAbandoned(clock.instant().minus(Duration.ofDays(1)), BATCH);
        if (expired > 0 || abandoned > 0) {
            log.info("Expired {} recordings and purged {} abandoned uploads", expired, abandoned);
        }
    }
}
