package org.gridsuite.monitor.server.metrics;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.TimeGauge;
import org.gridsuite.monitor.commons.types.processexecution.ProcessType;
import org.gridsuite.monitor.server.entities.processexecution.ProcessExecutionEntity;
import org.gridsuite.monitor.server.repositories.ProcessExecutionRepository;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.gridsuite.monitor.server.services.processexecution.AutomaticProcessExecutionService.AUTOMATIC_USER_ID;

@Service
public class MonitorMetrics {

    private final ProcessExecutionRepository repository;
    private final Map<String, AtomicLong> durationByType = new HashMap<>();

    public MonitorMetrics(ProcessExecutionRepository repository,
                                 MeterRegistry registry) {
        this.repository = repository;
        initializeMetrics(registry);
    }

    private void initializeMetrics(MeterRegistry registry) {
        for (ProcessType type : ProcessType.values()) {
            AtomicLong durationMillis = new AtomicLong();
            durationByType.put(type.name(), durationMillis);

            TimeGauge.builder("monitor.process.running.duration",
                    durationMillis, TimeUnit.MILLISECONDS, AtomicLong::get)
                .description("Elapsed time of the oldest running execution")
                .tag("processType", type.name())
                .register(registry);
        }
    }

    @Scheduled(fixedRate = 5, timeUnit = TimeUnit.SECONDS)
    public void computeMetrics() {
        List<ProcessExecutionEntity> runningProcessExecutions = repository.findOldestRunningByUserIdGroupByProcessType(AUTOMATIC_USER_ID);
        Instant now = Instant.now();

        Map<String, Long> newDurations = new HashMap<>();
        for (ProcessExecutionEntity processExecution : runningProcessExecutions) {
            long elapsedMillis = Duration.between(processExecution.getScheduledAt(), now).toMillis();
            newDurations.put(processExecution.getType(), elapsedMillis);
        }

        durationByType.forEach((type, gauge) ->
            gauge.set(newDurations.getOrDefault(type, 0L)));
    }
}
