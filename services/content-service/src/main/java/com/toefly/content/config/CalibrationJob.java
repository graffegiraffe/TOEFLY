package com.toefly.content.config;

import com.toefly.content.application.port.in.CalibrationUseCase;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** {@code ItemRecalibrationJob} of docs/08 §9.4: once a night on one replica. */
@Component
class CalibrationJob {

    private final CalibrationUseCase calibration;
    private final boolean enabled;

    CalibrationJob(
            CalibrationUseCase calibration, @Value("${toefly.content.calibration.enabled:true}") boolean enabled) {
        this.calibration = calibration;
        this.enabled = enabled;
    }

    @Scheduled(cron = "${toefly.content.calibration.cron:0 30 2 * * *}", zone = "UTC")
    @SchedulerLock(name = "content-item-recalibration", lockAtMostFor = "PT30M")
    void recalibrate() {
        if (enabled) {
            calibration.recalibrate();
        }
    }
}
