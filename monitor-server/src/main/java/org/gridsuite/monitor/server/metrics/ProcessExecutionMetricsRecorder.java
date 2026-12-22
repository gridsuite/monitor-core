package org.gridsuite.monitor.server.metrics;

import org.gridsuite.monitor.commons.types.processexecution.ProcessExecution;
import org.gridsuite.monitor.commons.types.processexecution.ProcessType;
import org.gridsuite.monitor.commons.types.result.ResultInfos;
import org.gridsuite.monitor.server.metrics.dto.ProcessExecutionMetrics;
import org.gridsuite.monitor.server.services.processexecution.ProcessExecutionTxService;
import org.gridsuite.monitor.server.services.result.ResultQueryParams;
import org.gridsuite.monitor.server.services.result.ResultService;
import org.gridsuite.monitor.server.types.SecurityAnalysisResultType;
import org.gridsuite.monitor.server.types.ShortCircuitResultType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.UUID;

import static org.gridsuite.monitor.server.services.processexecution.AutomaticProcessExecutionService.AUTOMATIC_USER_ID;

/**
 * Records execution metrics of automatic process executions once they are completed (best effort).
 */
@Component
public class ProcessExecutionMetricsRecorder {

    private static final Logger LOGGER = LoggerFactory.getLogger(ProcessExecutionMetricsRecorder.class);

    private final ProcessExecutionTxService processExecutionTxService;
    private final ResultService resultService;
    private final MonitorMetricsService monitorMetricsService;

    public ProcessExecutionMetricsRecorder(ProcessExecutionTxService processExecutionTxService,
                                           ResultService resultService,
                                           MonitorMetricsService monitorMetricsService) {
        this.processExecutionTxService = processExecutionTxService;
        this.resultService = resultService;
        this.monitorMetricsService = monitorMetricsService;
    }

    public void recordIfAutomatic(UUID executionId, ProcessType processType) {
        try {
            processExecutionTxService.getExecution(executionId)
                .filter(execution -> AUTOMATIC_USER_ID.equals(execution.userId()))
                .filter(execution -> execution.startedAt() != null && execution.completedAt() != null)
                .ifPresent(execution -> record(execution, processType));
        } catch (Exception e) {
            LOGGER.warn("Unable to record metrics for execution {}", executionId, e);
        }
    }

    private void record(ProcessExecution execution, ProcessType processType) {
        monitorMetricsService.recordProcessExecutionMetrics(
            new ProcessExecutionMetrics(
                execution.completedAt(),
                Duration.between(execution.startedAt(), execution.completedAt()),
                isResultAvailable(execution.id())),
            processType);
    }

    private boolean isResultAvailable(UUID executionId) {
        try {
            return processExecutionTxService.getResultInfos(executionId)
                .filter(infos -> !infos.isEmpty())
                .map(infos -> resultService.getResult(infos.getFirst(), probeParams(infos.getFirst())))
                .isPresent();
        } catch (Exception e) {
            LOGGER.debug("Result not available for execution {}", executionId, e);
            return false;
        }
    }

    private static ResultQueryParams probeParams(ResultInfos resultInfos) {
        String resultType = switch (resultInfos.resultType()) {
            case SECURITY_ANALYSIS -> SecurityAnalysisResultType.NMK_CONTINGENCIES.name();
            case SHORT_CIRCUIT -> ShortCircuitResultType.ALL_BUSES.name();
            default -> null;
        };
        return new ResultQueryParams(resultType, Pageable.ofSize(1), null);
    }
}
