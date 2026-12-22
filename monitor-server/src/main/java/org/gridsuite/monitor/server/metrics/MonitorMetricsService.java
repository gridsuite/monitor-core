package org.gridsuite.monitor.server.metrics;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.TimeGauge;
import org.gridsuite.monitor.commons.types.processexecution.ProcessStatus;
import org.gridsuite.monitor.commons.types.processexecution.ProcessType;
import org.gridsuite.monitor.server.entities.processexecution.ProcessExecutionEntity;
import org.gridsuite.monitor.server.metrics.dto.ProcessExecutionMetrics;
import org.gridsuite.monitor.server.metrics.dto.ProcessTypeCount;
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
import java.util.concurrent.atomic.AtomicReference;

import static org.gridsuite.monitor.server.services.processexecution.AutomaticProcessExecutionService.AUTOMATIC_USER_ID;

@Service
public class MonitorMetricsService {

    private final ProcessExecutionRepository repository;
    private final Map<String, AtomicLong> scheduledExecutionByType = new HashMap<>();
    private final AtomicLong lastNetworkReceivedNotificationTimestamp = new AtomicLong();
    private final Map<String, AtomicLong> scheduledDurationByType = new HashMap<>();
    private final Map<String, AtomicLong> runningDurationByType = new HashMap<>();
    private final Map<String, AtomicReference<ProcessExecutionMetrics>> processExecutionMetricsByType = new HashMap<>();

    public MonitorMetricsService(ProcessExecutionRepository repository,
                                 MeterRegistry registry) {
        this.repository = repository;
        initializeMetrics(registry);
    }

    private void initializeMetrics(MeterRegistry registry) {
        for (ProcessType type : ProcessType.values()) {
            AtomicLong scheduledCount = new AtomicLong();
            scheduledExecutionByType.put(type.name(), scheduledCount);

            Gauge.builder("monitor.business.process.scheduled.count",
                    scheduledCount, AtomicLong::get)
                .description("Scheduled process execution count")
                .tag("processType", type.name())
                .register(registry);

            AtomicLong scheduledToRunningDuration = new AtomicLong();
            scheduledDurationByType.put(type.name(), scheduledToRunningDuration);

            TimeGauge.builder("monitor.business.process.scheduled.duration",
                    scheduledToRunningDuration, TimeUnit.MILLISECONDS, AtomicLong::get)
                .description("Elapsed time between scheduled and running status")
                .tag("processType", type.name())
                .register(registry);

            AtomicLong runningToCompletedDuration = new AtomicLong();
            runningDurationByType.put(type.name(), runningToCompletedDuration);

            TimeGauge.builder("monitor.business.process.running.duration",
                    runningToCompletedDuration, TimeUnit.MILLISECONDS, AtomicLong::get)
                .description("Elapsed time between running and completed status")
                .tag("processType", type.name())
                .register(registry);

            AtomicReference<ProcessExecutionMetrics> processExecutionMetrics =
                new AtomicReference<>(new ProcessExecutionMetrics(Instant.EPOCH, Duration.ZERO, false));
            processExecutionMetricsByType.put(type.name(), processExecutionMetrics);

            TimeGauge.builder(
                "monitor.business.process.execution.duration",
                    processExecutionMetrics, TimeUnit.MILLISECONDS,
                    metrics -> metrics.get().duration().toMillis())
                .description("TO CHANGE")
                .tag("processType", type.name())
                .register(registry);

            TimeGauge.builder(
                    "monitor.business.process.execution.timestamp",
                    processExecutionMetrics, TimeUnit.MILLISECONDS,
                    metrics -> metrics.get().completedAt().toEpochMilli())
                .description("TO CHANGE")
                .tag("processType", type.name())
                .register(registry);

            Gauge.builder(
                    "monitor.business.process.execution.isResultAvailable",
                    processExecutionMetrics,
                    metrics -> metrics.get().isResultAvailable() ? 1.0 : 0.0)
                .description("TO CHANGE")
                .tag("processType", type.name())
                .register(registry);
        }

        Gauge.builder(
                "monitor.business.notification.network.last",
                lastNetworkReceivedNotificationTimestamp,
                AtomicLong::get)
            .description("Timestamp of the last network received notification")
            .baseUnit("seconds")
            .register(registry);
    }

    @Scheduled(fixedRate = 30, timeUnit = TimeUnit.SECONDS)
    public void computeLowFrequencyMetrics() {
        List<ProcessTypeCount> scheduledExecutionsCount = repository.countScheduledByProcessTypeByUserId(AUTOMATIC_USER_ID);

        Map<String, Long> newCounts = new HashMap<>();
        for (ProcessTypeCount countByType : scheduledExecutionsCount) {
            newCounts.put(countByType.processType(), countByType.count());
        }

        scheduledExecutionByType.forEach((type, gauge) ->
            gauge.set(newCounts.getOrDefault(type, 0L)));
    }

    @Scheduled(fixedRate = 5, timeUnit = TimeUnit.SECONDS)
    public void computeHighFrequencyMetrics() {
        List<ProcessExecutionEntity> scheduledExecutions =
            repository.findLastScheduledAtExecutionsByProcessTypeByUserId(AUTOMATIC_USER_ID)
                .stream().filter(execution -> execution.getStatus() == ProcessStatus.SCHEDULED)
                .toList();

        Instant now = Instant.now();
        Map<String, Long> newDurations = new HashMap<>();
        for (ProcessExecutionEntity processExecution : scheduledExecutions) {
            long elapsedMillis = Duration.between(processExecution.getScheduledAt(), now).toMillis();
            newDurations.put(processExecution.getType(), elapsedMillis);
        }

        scheduledDurationByType.forEach((type, gauge) ->
            gauge.set(newDurations.getOrDefault(type, 0L)));

        List<ProcessExecutionEntity> runningExecutions = repository.findLastStartedAtExecutionsByProcessTypeByUserId(AUTOMATIC_USER_ID)
            .stream().filter(execution -> execution.getStatus() == ProcessStatus.RUNNING)
            .toList();
        now = Instant.now();

        Map<String, Long> newDurations2 = new HashMap<>();
        for (ProcessExecutionEntity processExecution : runningExecutions) {
            long elapsedMillis = Duration.between(processExecution.getStartedAt(), now).toMillis();
            newDurations2.put(processExecution.getType(), elapsedMillis);
        }

        runningDurationByType.forEach((type, gauge) ->
            gauge.set(newDurations2.getOrDefault(type, 0L)));
    }

    public void recordNetworkReceivedNotification() {
        lastNetworkReceivedNotificationTimestamp.set(Instant.now().getEpochSecond());
    }

    public void recordProcessExecutionMetrics(ProcessExecutionMetrics processExecutionMetrics, ProcessType processType) {
        processExecutionMetricsByType.get(processType.name()).set(processExecutionMetrics);
    }
}
