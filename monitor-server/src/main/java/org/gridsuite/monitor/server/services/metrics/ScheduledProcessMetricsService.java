/**
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.gridsuite.monitor.server.services.metrics;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.TimeGauge;
import org.gridsuite.monitor.commons.types.processexecution.ProcessStatus;
import org.gridsuite.monitor.commons.types.processexecution.ProcessType;
import org.gridsuite.monitor.server.entities.processexecution.ProcessExecutionEntity;
import org.gridsuite.monitor.server.repositories.ProcessExecutionRepository;
import org.gridsuite.monitor.server.services.metrics.dto.ProcessTypeCount;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.gridsuite.monitor.server.services.processexecution.AutomaticProcessExecutionService.AUTOMATIC_USER_ID;

@Service
public class ScheduledProcessMetricsService {

    private static final String PROCESS_TYPE_TAG = "processType";

    private final ProcessExecutionRepository processExecutionRepository;
    private final Map<String, AtomicLong> scheduledExecutionsCounts = new HashMap<>();
    private final Map<String, AtomicLong> currentExecutionsScheduledDurations = new HashMap<>();
    private final Map<String, AtomicLong> currentExecutionsRunningDurations = new HashMap<>();

    public ScheduledProcessMetricsService(ProcessExecutionRepository processExecutionRepository, MeterRegistry registry) {
        this.processExecutionRepository = processExecutionRepository;
        for (ProcessType type : ProcessType.values()) {
            scheduledExecutionsCounts.put(type.name(), buildCountMetric(registry,
                "monitor.business.process.scheduled.count", "Scheduled process execution count", type));
            currentExecutionsScheduledDurations.put(type.name(), buildDurationMetric(registry,
                "monitor.business.process.scheduled.duration", "Elapsed time between scheduled and running status", type));
            currentExecutionsRunningDurations.put(type.name(), buildDurationMetric(registry,
                "monitor.business.process.running.duration", "Elapsed time between running and completed status", type));
        }
    }

    private static AtomicLong buildCountMetric(MeterRegistry registry, String name, String description, ProcessType type) {
        AtomicLong value = new AtomicLong();
        Gauge.builder(name, value, AtomicLong::get)
            .description(description)
            .tag(PROCESS_TYPE_TAG, type.name())
            .register(registry);
        return value;
    }

    private static AtomicLong buildDurationMetric(MeterRegistry registry, String name, String description, ProcessType type) {
        AtomicLong value = new AtomicLong();
        TimeGauge.builder(name, value, TimeUnit.MILLISECONDS, AtomicLong::get)
            .description(description)
            .tag(PROCESS_TYPE_TAG, type.name())
            .register(registry);
        return value;
    }

    @Scheduled(fixedRate = 30, timeUnit = TimeUnit.SECONDS)
    public void refreshScheduledCounts() {
        Map<String, Long> counts = processExecutionRepository.countScheduledByProcessTypeByUserId(AUTOMATIC_USER_ID).stream()
            .collect(Collectors.toMap(ProcessTypeCount::processType, ProcessTypeCount::count));
        updateGauges(scheduledExecutionsCounts, counts);
    }

    @Scheduled(fixedRate = 5, timeUnit = TimeUnit.SECONDS)
    public void refreshCurrentExecutionsDurations() {
        updateGauges(currentExecutionsScheduledDurations, getElapsedTimeByProcessType(
            processExecutionRepository.findLastScheduledAtExecutionsByProcessTypeByUserId(AUTOMATIC_USER_ID),
            ProcessStatus.SCHEDULED, ProcessExecutionEntity::getScheduledAt));
        updateGauges(currentExecutionsRunningDurations, getElapsedTimeByProcessType(
            processExecutionRepository.findLastStartedAtExecutionsByProcessTypeByUserId(AUTOMATIC_USER_ID),
            ProcessStatus.RUNNING, ProcessExecutionEntity::getStartedAt));
    }

    private static void updateGauges(Map<String, AtomicLong> gauges, Map<String, Long> values) {
        gauges.forEach((type, gauge) -> gauge.set(values.getOrDefault(type, 0L)));
    }

    private static Map<String, Long> getElapsedTimeByProcessType(List<ProcessExecutionEntity> lastExecutions,
                                                                 ProcessStatus status,
                                                                 Function<ProcessExecutionEntity, Instant> startTimeGetter) {
        Instant now = Instant.now();
        return lastExecutions.stream()
            // Only track elapsed time for executions that are still SCHEDULED or RUNNING.
            .filter(execution -> execution.getStatus() == status)
            .collect(Collectors.toMap(
                ProcessExecutionEntity::getType,
                execution -> Duration.between(startTimeGetter.apply(execution), now).toMillis()
            ));
    }
}
