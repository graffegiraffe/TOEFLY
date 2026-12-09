package com.toefly.planning.config;

import com.toefly.planning.application.port.in.ApprovalDeadlineUseCase;
import com.toefly.planning.application.port.in.RolloverUseCase;
import javax.sql.DataSource;
import net.javacrumbs.shedlock.core.LockProvider;
import net.javacrumbs.shedlock.provider.jdbctemplate.JdbcTemplateLockProvider;
import net.javacrumbs.shedlock.spring.annotation.EnableSchedulerLock;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * The local midnight of every learner (docs/12, phase 4, decision 7) and the drafts whose 48 hours for the tutor are
 * over (docs/03 §10.7, AC-04.08.2), checked every 5 minutes on one replica.
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@EnableSchedulerLock(defaultLockAtMostFor = "PT10M")
@ConditionalOnProperty(name = "toefly.planning.rollover.enabled", havingValue = "true", matchIfMissing = true)
public class RolloverJob {

    private static final Logger log = LoggerFactory.getLogger(RolloverJob.class);

    private final RolloverUseCase rollover;
    private final ApprovalDeadlineUseCase approvals;

    public RolloverJob(RolloverUseCase rollover, ApprovalDeadlineUseCase approvals) {
        this.rollover = rollover;
        this.approvals = approvals;
    }

    @Bean
    LockProvider lockProvider(DataSource dataSource) {
        return new JdbcTemplateLockProvider(JdbcTemplateLockProvider.Configuration.builder()
                .withJdbcTemplate(new JdbcTemplate(dataSource))
                .usingDbTime()
                .build());
    }

    @Scheduled(fixedDelayString = "${toefly.planning.rollover.interval:PT5M}", initialDelayString = "PT20S")
    @SchedulerLock(name = "planning-day-rollover")
    public void run() {
        int changed = rollover.rolloverAll();
        if (changed > 0) {
            log.info("Rolled over the day of {} plans", changed);
        }
    }

    @Scheduled(fixedDelayString = "${toefly.planning.rollover.interval:PT5M}", initialDelayString = "PT30S")
    @SchedulerLock(name = "planning-auto-publish")
    public void autoPublish() {
        int published = approvals.autoPublishDue();
        if (published > 0) {
            log.info("Published {} drafts without the tutor after 48 hours", published);
        }
    }
}
