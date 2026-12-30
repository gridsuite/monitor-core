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
import org.gridsuite.monitor.commons.types.processexecution.ProcessExecution;
import org.gridsuite.monitor.commons.types.processexecution.ProcessType;
import org.gridsuite.monitor.commons.types.result.ResultInfos;
import org.gridsuite.monitor.server.services.processexecution.ProcessExecutionTxService;
import org.gridsuite.monitor.server.services.result.ResultQueryParams;
import org.gridsuite.monitor.server.services.result.ResultService;
import org.gridsuite.monitor.server.types.SecurityAnalysisResultType;
import org.gridsuite.monitor.server.types.ShortCircuitResultType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.gridsuite.monitor.server.services.processexecution.AutomaticProcessExecutionService.AUTOMATIC_USER_ID;

@Service
public class CompletedExecutionMetricsService {

    private static final Logger LOGGER = LoggerFactory.getLogger(CompletedExecutionMetricsService.class);
    private static final String PROCESS_TYPE_TAG = "processType";

    private record LastExecution(Instant completedAt, Duration duration, boolean resultAvailable) {
    }

    private final ProcessExecutionTxService processExecutionTxService;
    private final ResultService resultService;
    private final Map<String, AtomicReference<LastExecution>> lastExecutionByType = new HashMap<>();

    public CompletedExecutionMetricsService(ProcessExecutionTxService processExecutionTxService,
                                            ResultService resultService,
                                            MeterRegistry registry) {
        this.processExecutionTxService = processExecutionTxService;
        this.resultService = resultService;
        for (ProcessType type : ProcessType.values()) {
            registerGauges(registry, type);
        }
    }

    private void registerGauges(MeterRegistry registry, ProcessType type) {
        AtomicReference<LastExecution> last = new AtomicReference<>(new LastExecution(Instant.EPOCH, Duration.ZERO, false));
        lastExecutionByType.put(type.name(), last);

        TimeGauge.builder("monitor.process.execution.duration",
                last, TimeUnit.MILLISECONDS, ref -> ref.get().duration().toMillis())
            .description("Duration of the last completed execution")
            .tag(PROCESS_TYPE_TAG, type.name())
            .register(registry);

        TimeGauge.builder("monitor.process.execution.timestamp",
                last, TimeUnit.MILLISECONDS, ref -> ref.get().completedAt().toEpochMilli())
            .description("Completion timestamp of the last completed execution")
            .tag(PROCESS_TYPE_TAG, type.name())
            .register(registry);

        Gauge.builder("monitor.process.execution.isResultAvailable",
                last, ref -> ref.get().resultAvailable() ? 1.0 : 0.0)
            .description("Whether the result of the last completed execution is available (1) or not (0)")
            .tag(PROCESS_TYPE_TAG, type.name())
            .register(registry);
    }

    public void recordMetricsIfAutomaticUser(UUID executionId, ProcessType processType) {
        try {
            processExecutionTxService.getExecution(executionId)
                .filter(execution -> AUTOMATIC_USER_ID.equals(execution.userId()))
                .filter(execution -> execution.startedAt() != null && execution.completedAt() != null)
                .ifPresent(execution -> recordMetrics(execution, processType));
        } catch (Exception e) {
            LOGGER.warn("Unable to record metrics for execution {}", executionId, e);
        }
    }

    private void recordMetrics(ProcessExecution execution, ProcessType processType) {
        lastExecutionByType.get(processType.name()).set(new LastExecution(
            execution.completedAt(),
            Duration.between(execution.startedAt(), execution.completedAt()),
            isResultAvailable(execution.id())));
    }

    @SuppressWarnings("checkstyle:IllegalCatch")
    // catching Exception here is expected so we can track any exception leading to result unavailability
    private boolean isResultAvailable(UUID executionId) {
        try {
            return processExecutionTxService.getResultInfos(executionId)
                .filter(infos -> !infos.isEmpty())
                .map(infos -> resultService.getResult(infos.getFirst(), makeGetResultsParams(infos.getFirst())))
                .isPresent();
        } catch (Exception e) {
            LOGGER.debug("Result not available for execution {}", executionId, e);
            return false;
        }
    }

    private static ResultQueryParams makeGetResultsParams(ResultInfos resultInfos) {
        String resultType = switch (resultInfos.resultType()) {
            case SECURITY_ANALYSIS -> SecurityAnalysisResultType.NMK_CONTINGENCIES.name();
            case SHORT_CIRCUIT -> ShortCircuitResultType.ALL_BUSES.name();
            default -> null;
        };
        return new ResultQueryParams(resultType, Pageable.ofSize(1), null);
    }
}
