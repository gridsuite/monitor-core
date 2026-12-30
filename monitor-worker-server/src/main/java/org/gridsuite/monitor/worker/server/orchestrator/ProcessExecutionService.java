/**
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.gridsuite.monitor.worker.server.orchestrator;

import org.gridsuite.monitor.commons.types.messaging.ProcessExecutionStatusUpdate;
import org.gridsuite.monitor.commons.types.messaging.ProcessExecutionStep;
import org.gridsuite.monitor.commons.types.messaging.ProcessRunMessage;
import org.gridsuite.monitor.commons.types.processconfig.ProcessConfig;
import org.gridsuite.monitor.commons.types.processexecution.*;
import org.gridsuite.monitor.worker.server.clients.MonitorRestClient;
import org.gridsuite.monitor.worker.server.clients.ReportRestClient;
import org.gridsuite.monitor.worker.server.core.context.ProcessExecutionContext;
import org.gridsuite.monitor.worker.server.core.context.StepWithContext;
import org.gridsuite.monitor.worker.server.core.exceptions.ProcessCancelledException;
import org.gridsuite.monitor.worker.server.core.exceptions.WorkerShutdownException;
import org.gridsuite.monitor.worker.server.core.messaging.Notificator;
import org.gridsuite.monitor.worker.server.core.orchestrator.ProcessExecutor;
import org.gridsuite.monitor.worker.server.core.orchestrator.StepExecutor;
import org.gridsuite.monitor.worker.server.core.process.Process;
import org.gridsuite.monitor.worker.server.core.process.ProcessStep;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * @author Antoine Bouhours <antoine.bouhours at rte-france.com>
 */
@Service
public class ProcessExecutionService implements ProcessExecutor {

    private final Map<ProcessType, Process<? extends ProcessConfig>> processes;
    private final StepExecutor stepExecutor;
    private final Notificator notificationService;
    private final String executionEnvName;
    private final ReportRestClient reportRestClient;
    private final MonitorRestClient monitorRestClient;
    private final TaskManager taskManager;

    public ProcessExecutionService(List<Process<? extends ProcessConfig>> processList,
                                   StepExecutor stepExecutor,
                                   Notificator notificationService,
                                   ReportRestClient reportRestClient,
                                   MonitorRestClient monitorRestClient,
                                   TaskManager taskManager,
                                   @Value("${worker.execution-env-name:default-env}") String executionEnvName) {
        this.processes = processList.stream()
            .collect(Collectors.toMap(Process::getProcessType, w -> w));
        this.stepExecutor = stepExecutor;
        this.notificationService = notificationService;
        this.executionEnvName = executionEnvName;
        this.reportRestClient = reportRestClient;
        this.monitorRestClient = monitorRestClient;
        this.taskManager = taskManager;
    }

    @Override
    public <T extends ProcessConfig> void executeProcess(ProcessRunMessage<T> runMessage) {
        @SuppressWarnings("unchecked") // safe: ProcessType uniquely maps to a Process with the matching ProcessConfig subtype
        Process<T> process = (Process<T>) processes.get(runMessage.processType());
        if (process == null) {
            throw new IllegalArgumentException("No process found for type: " + runMessage.processType());
        }

        taskManager.registerExecution(runMessage.executionId());
        try {
            if (monitorRestClient.isExecutionCanceled(runMessage.executionId())) {
                return;
            }

            ProcessExecutionContext<T> context = new ProcessExecutionContext<>(
                runMessage.executionId(),
                runMessage.caseUuid(),
                runMessage.config(),
                runMessage.reportId(),
                executionEnvName,
                runMessage.debugFileLocation()
            );

            try {
                taskManager.checkCancellation(runMessage.executionId());
                updateExecutionStatus(context, ProcessStatus.RUNNING);
                reportRestClient.sendReport(context.getReportId(), context.getReportNode());
                List<StepWithContext<T>> steps = initializeSteps(process, context);
                executeSteps(context, steps);
                taskManager.checkCancellation(runMessage.executionId());
                updateExecutionStatus(context, ProcessStatus.COMPLETED);
            } catch (ProcessCancelledException _) {
                updateExecutionStatus(context, ProcessStatus.CANCELED);
            } catch (WorkerShutdownException e) {
                throw e;
            } catch (Exception e) {
                if (taskManager.isShuttingDown()) {
                    throw new WorkerShutdownException(e);
                }
                updateExecutionStatus(context, ProcessStatus.FAILED);
                throw e;
            }
        } finally {
            taskManager.unregisterExecution(runMessage.executionId());
        }
    }

    private <T extends ProcessConfig> List<StepWithContext<T>> initializeSteps(Process<T> process, ProcessExecutionContext<T> context) {
        List<ProcessStep<T>> processSteps = process.getSteps();
        List<StepWithContext<T>> steps = IntStream.range(0, processSteps.size())
                .mapToObj(i -> {
                    ProcessStep<T> step = processSteps.get(i);
                    return new StepWithContext<>(step, context.createStepContext(step.getType(), i));
                })
                .toList();
        updateExecutionStepsStatuses(context, steps, StepStatus.SCHEDULED, 0);
        return steps;
    }

    private <T extends ProcessConfig> void executeSteps(ProcessExecutionContext<T> context, List<StepWithContext<T>> steps) {
        for (int i = 0; i < steps.size(); i++) {
            try {
                taskManager.checkCancellation(context.getExecutionId());
                stepExecutor.executeStep(steps.get(i));
            } catch (WorkerShutdownException e) {
                throw e;
            } catch (Exception e) {
                if (taskManager.isShuttingDown()) {
                    throw new WorkerShutdownException(e);
                }
                skipRemainingSteps(context, steps, i + 1);
                throw e;
            }
        }
    }

    private <T extends ProcessConfig> void skipRemainingSteps(ProcessExecutionContext<T> context, List<StepWithContext<T>> steps, int fromIndex) {
        updateExecutionStepsStatuses(context, steps, StepStatus.SKIPPED, fromIndex);
    }

    private <T extends ProcessConfig> void updateExecutionStatus(ProcessExecutionContext<T> context, ProcessStatus status) {
        ProcessExecutionStatusUpdate processExecutionStatusUpdate = new ProcessExecutionStatusUpdate(
            status,
            context.getExecutionEnvName(),
            status == ProcessStatus.RUNNING ? Instant.now() : null,
            status.isTerminal() ? Instant.now() : null
        );

        notificationService.updateExecutionStatus(context.getExecutionId(), context.getConfig().processType(), processExecutionStatusUpdate);
    }

    private <T extends ProcessConfig> void updateExecutionStepsStatuses(ProcessExecutionContext<T> context, List<StepWithContext<T>> steps, StepStatus status, int fromIndex) {
        List<ProcessExecutionStep> updatedSteps = IntStream.range(fromIndex, steps.size())
                .mapToObj(i -> {
                    var stepExecutionContext = steps.get(i).stepExecutionContext();
                    return ProcessExecutionStep.builder()
                        .id(stepExecutionContext.getStepExecutionId())
                        .stepType(stepExecutionContext.getProcessStepType().getName())
                        .stepOrder(stepExecutionContext.getStepOrder())
                        .status(status)
                        .startedAt(status == StepStatus.SKIPPED ? Instant.now() : null)
                        .completedAt(status == StepStatus.SKIPPED ? Instant.now() : null)
                        .build();
                })
                .toList();

        notificationService.updateStepsStatuses(context.getExecutionId(), context.getConfig().processType(), updatedSteps);
    }
}
