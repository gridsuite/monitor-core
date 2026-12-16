package org.gridsuite.monitor.server.metrics;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.TimeGauge;
import org.gridsuite.monitor.commons.types.processexecution.ProcessType;
import org.gridsuite.monitor.server.metrics.dto.ProcessTypeCount;
import org.gridsuite.monitor.server.repositories.ProcessExecutionRepository;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.gridsuite.monitor.server.services.processexecution.AutomaticProcessExecutionService.AUTOMATIC_USER_ID;

@Service
public class MonitorMetrics {

    private final ProcessExecutionRepository repository;
    private final Map<String, AtomicLong> scheduledExecutionByType = new HashMap<>();

    public MonitorMetrics(ProcessExecutionRepository repository,
                                 MeterRegistry registry) {
        this.repository = repository;
        initializeMetrics(registry);
    }

    private void initializeMetrics(MeterRegistry registry) {
        for (ProcessType type : ProcessType.values()) {
            AtomicLong durationMillis = new AtomicLong();
            scheduledExecutionByType.put(type.name(), durationMillis);

            Gauge.builder("monitor.process.scheduled.count",
                    durationMillis, AtomicLong::get)
                .description("Scheduled process execution count")
                .tag("processType", type.name())
                .register(registry);
        }
    }

    @Scheduled(fixedRate = 5, timeUnit = TimeUnit.SECONDS)
    public void computeMetrics() {
        List<ProcessTypeCount> scheduledExecutionsCount = repository.countScheduledByProcessTypeByUserId(AUTOMATIC_USER_ID);

        Map<String, Long> newCounts = new HashMap<>();
        for (ProcessTypeCount countByType : scheduledExecutionsCount) {
            newCounts.put(countByType.processType(), countByType.count());
        }

        scheduledExecutionByType.forEach((type, gauge) ->
            gauge.set(newCounts.getOrDefault(type, 0L)));
    }
}
