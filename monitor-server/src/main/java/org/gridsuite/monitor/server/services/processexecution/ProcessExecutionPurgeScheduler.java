package org.gridsuite.monitor.server.services.processexecution;

import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.gridsuite.monitor.server.repositories.ProcessExecutionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

@Service
public class ProcessExecutionPurgeScheduler {
    private static final Logger LOGGER = LoggerFactory.getLogger(ProcessExecutionPurgeScheduler.class);
    private final ProcessExecutionRepository processExecutionRepository;

    @Value("${monitor.process-execution.purge.retention-days:90}")
    long retentionDays;

    public ProcessExecutionPurgeScheduler(ProcessExecutionRepository processExecutionRepository) {
        this.processExecutionRepository = processExecutionRepository;
    }

    @Scheduled(cron = "${monitor.process-execution.purge.cron}", zone = "UTC")
    @SchedulerLock(name = "ProcessExecutionPurgeScheduler_purgeExpiredProcessExecutions")
    @Transactional
    public void purgeExpiredProcessExecutions() {
        Instant now = Instant.now();
        LOGGER.info("Purging expired process executions cron starting execution at {}", now);
        Instant deleteBeforeDate = now.minus(retentionDays, ChronoUnit.DAYS);

        processExecutionRepository.deleteAllByScheduledAtBeforeAndRetainedFalse(deleteBeforeDate);
    }
}
