package org.gridsuite.monitor.server.services.processexecution;

import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

@Service
public class ProcessExecutionPurgeScheduler {
    private static final Logger LOGGER = LoggerFactory.getLogger(ProcessExecutionPurgeScheduler.class);
    private final ProcessExecutionService processExecutionService;

    private final long retentionDays;

    public ProcessExecutionPurgeScheduler(ProcessExecutionService processExecutionService,
                                          @Value("${monitor.process-execution.purge.retention-days:90}") long retentionDays) {
        this.processExecutionService = processExecutionService;
        this.retentionDays = retentionDays;
    }

    @Scheduled(cron = "${monitor.process-execution.purge.cron}", zone = "UTC")
    @SchedulerLock(name = "ProcessExecutionPurgeScheduler_purgeExpiredProcessExecutions")
    public void purgeExpiredProcessExecutions() {
        Instant now = Instant.now();
        LOGGER.info("Purging expired process executions cron starting execution at {}", now);
        Instant deleteBeforeDate = now.minus(retentionDays, ChronoUnit.DAYS);

        int purged = processExecutionService.purgeExpiredExecutions(deleteBeforeDate);
        LOGGER.info("Purged {} expired process executions", purged);
    }
}
