/**
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.gridsuite.monitor.worker.server.orchestrator;

import com.powsybl.commons.report.ReportNode;
import org.gridsuite.monitor.commons.types.messaging.ProcessExecutionStep;
import org.gridsuite.monitor.commons.types.processconfig.ProcessConfig;
import org.gridsuite.monitor.commons.types.processexecution.ProcessType;
import org.gridsuite.monitor.commons.types.processexecution.StepStatus;
import org.gridsuite.monitor.worker.server.clients.ReportRestClient;
import org.gridsuite.monitor.worker.server.core.context.ProcessExecutionContext;
import org.gridsuite.monitor.worker.server.core.context.ProcessStepExecutionContext;
import org.gridsuite.monitor.worker.server.core.context.StepWithContext;
import org.gridsuite.monitor.worker.server.core.exceptions.ProcessCancelledException;
import org.gridsuite.monitor.worker.server.core.exceptions.WorkerShutdownException;
import org.gridsuite.monitor.worker.server.core.process.ProcessStep;
import org.gridsuite.monitor.worker.server.core.process.ProcessStepType;
import org.gridsuite.monitor.worker.server.messaging.NotificationService;
import org.gridsuite.monitor.worker.server.utils.ReportTestUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * @author Antoine Bouhours <antoine.bouhours at rte-france.com>
 */
@ExtendWith(MockitoExtension.class)
class StepExecutionServiceTest {
    @Mock
    private NotificationService notificationService;

    @Mock
    private ReportRestClient reportRestClient;

    @Mock
    private TaskManager taskManager;

    @Mock
    private ProcessStep<ProcessConfig> processStep;

    @Mock
    private ProcessStepType processStepType;

    private StepExecutionService stepExecutionService;

    @BeforeEach
    void setUp() {
        stepExecutionService = new StepExecutionService(notificationService, reportRestClient, taskManager);
    }

    @Test
    void executeStepShouldCompleteSuccessfullyWhenNoExceptionThrown() {
        UUID executionId = UUID.randomUUID();
        int stepOrder = 1;
        UUID processReportId = UUID.randomUUID();
        when(processStepType.getName()).thenReturn("TEST_STEP");
        ProcessStepExecutionContext<ProcessConfig> context = createStepExecutionContext(executionId, processReportId, stepOrder);
        doNothing().when(processStep).execute(context);

        assertThat(context.getStartedAt()).isNull();
        stepExecutionService.executeStep(new StepWithContext<>(processStep, context));

        verify(processStep).execute(context);
        verify(reportRestClient).sendReportChildren(any(UUID.class), any(ReportNode.class));
        verify(notificationService, times(2)).updateStepStatus(eq(executionId), eq(ProcessType.SECURITY_ANALYSIS), any(ProcessExecutionStep.class));
        InOrder inOrder = inOrder(notificationService);
        inOrder.verify(notificationService).updateStepStatus(eq(executionId), eq(ProcessType.SECURITY_ANALYSIS), argThat(step ->
                step.getStatus() == StepStatus.RUNNING &&
                        "TEST_STEP".equals(step.getStepType()) &&
                        stepOrder == step.getStepOrder()
        ));
        inOrder.verify(notificationService).updateStepStatus(eq(executionId), eq(ProcessType.SECURITY_ANALYSIS), argThat(step ->
                step.getStatus() == StepStatus.COMPLETED &&
                        step.getCompletedAt() != null
        ));

        verifyNoMoreInteractions(notificationService);
    }

    @Test
    void executeStepShouldCompleteSuccessfullyWhenReportSendingFails() {
        UUID executionId = UUID.randomUUID();
        int stepOrder = 1;
        UUID processReportId = UUID.randomUUID();
        when(processStepType.getName()).thenReturn("TEST_STEP");
        ProcessStepExecutionContext<ProcessConfig> context = createStepExecutionContext(executionId, processReportId, stepOrder);
        doNothing().when(processStep).execute(context);
        doThrow(new RuntimeException("Report server down")).when(reportRestClient).sendReportChildren(any(UUID.class), any(ReportNode.class));

        stepExecutionService.executeStep(new StepWithContext<>(processStep, context));

        verify(processStep).execute(context);
        verify(reportRestClient).sendReportChildren(processReportId, context.getReportNode());
        verify(notificationService, times(2)).updateStepStatus(eq(executionId), eq(ProcessType.SECURITY_ANALYSIS), any(ProcessExecutionStep.class));
        InOrder inOrder = inOrder(notificationService);
        inOrder.verify(notificationService).updateStepStatus(eq(executionId), eq(ProcessType.SECURITY_ANALYSIS), argThat(step ->
                step.getStatus() == StepStatus.RUNNING &&
                        "TEST_STEP".equals(step.getStepType()) &&
                        step.getStartedAt() != null &&
                        stepOrder == step.getStepOrder()
        ));
        inOrder.verify(notificationService).updateStepStatus(eq(executionId), eq(ProcessType.SECURITY_ANALYSIS), argThat(step ->
                step.getStatus() == StepStatus.COMPLETED &&
                        step.getCompletedAt() != null
        ));

        verifyNoMoreInteractions(notificationService);
    }

    @Test
    void executeStepShouldSendFailedStatusAndReportErrorWhenExceptionThrown() {
        UUID executionId = UUID.randomUUID();
        UUID processReportId = UUID.randomUUID();
        int stepOrder = 2;
        when(processStepType.getName()).thenReturn("FAILING_STEP");
        ProcessStepExecutionContext<ProcessConfig> context = createStepExecutionContext(executionId, processReportId, stepOrder);
        RuntimeException stepException = new RuntimeException("Step execution failed");
        doThrow(stepException).when(processStep).execute(context);
        StepWithContext<ProcessConfig> stepWithContext = new StepWithContext<>(processStep, context);

        RuntimeException thrownException = assertThrows(
            RuntimeException.class,
            () -> stepExecutionService.executeStep(stepWithContext)
        );

        assertTrue(ReportTestUtils.assertMessageFoundFromReporter("Technical error: java.lang.RuntimeException: Step execution failed", "monitor.worker.server.step.error", context.getReportNode()));
        assertEquals("Step execution failed", thrownException.getMessage());

        verify(notificationService, times(2)).updateStepStatus(eq(executionId), eq(ProcessType.SECURITY_ANALYSIS), any(ProcessExecutionStep.class));
        InOrder inOrder = inOrder(notificationService);
        inOrder.verify(notificationService).updateStepStatus(eq(executionId), eq(ProcessType.SECURITY_ANALYSIS), argThat(step ->
                step.getStatus() == StepStatus.RUNNING &&
                        "FAILING_STEP".equals(step.getStepType()) &&
                        step.getStartedAt() != null &&
                        stepOrder == step.getStepOrder()
        ));
        inOrder.verify(notificationService).updateStepStatus(eq(executionId), eq(ProcessType.SECURITY_ANALYSIS), argThat(step ->
                step.getStatus() == StepStatus.FAILED &&
                        step.getCompletedAt() != null
        ));
        ArgumentCaptor<ProcessExecutionStep> updates = ArgumentCaptor.forClass(ProcessExecutionStep.class);
        verify(notificationService, times(2)).updateStepStatus(eq(executionId), eq(ProcessType.SECURITY_ANALYSIS), updates.capture());
        assertThat(updates.getAllValues().get(1).getStartedAt()).isEqualTo(updates.getAllValues().get(0).getStartedAt());

        verifyNoMoreInteractions(notificationService);

        // Verify report was sent on failure
        verify(reportRestClient).sendReportChildren(any(UUID.class), any(ReportNode.class));
    }

    @Test
    void executeStepShouldSetStartedAtWhenExecutionBegins() {
        UUID executionId = UUID.randomUUID();
        when(processStepType.getName()).thenReturn("TEST_STEP");
        ProcessStepExecutionContext<ProcessConfig> context = createStepExecutionContext(executionId, UUID.randomUUID(), 0);

        assertThat(context.getStartedAt()).isNull();
        Instant before = Instant.now();
        stepExecutionService.executeStep(new StepWithContext<>(processStep, context));

        assertThat(context.getStartedAt()).isBetween(before, Instant.now());
    }

    @Test
    void executeStepShouldCancelWhenInterruptedDuringAsyncExecution() {
        UUID executionId = UUID.randomUUID();
        when(processStepType.getName()).thenReturn("TEST_STEP");
        ProcessStepExecutionContext<ProcessConfig> context = createStepExecutionContext(executionId, UUID.randomUUID(), 0);
        doThrow(new ProcessCancelledException("Execution interrupted", new InterruptedException("Interrupted")))
            .when(processStep).execute(context);

        StepWithContext<ProcessConfig> stepWithContext = new StepWithContext<>(processStep, context);
        assertThrows(ProcessCancelledException.class, () -> stepExecutionService.executeStep(stepWithContext));

        verify(notificationService).updateStepStatus(eq(executionId), eq(ProcessType.SECURITY_ANALYSIS), argThat(step ->
                step.getStatus() == StepStatus.CANCELED
        ));
    }

    @Test
    void executeStepShouldCancelWhenCancelledDuringAsyncExecution() {
        UUID executionId = UUID.randomUUID();
        when(processStepType.getName()).thenReturn("TEST_STEP");
        ProcessStepExecutionContext<ProcessConfig> context = createStepExecutionContext(executionId, UUID.randomUUID(), 0);
        doThrow(new CancellationException("Cancelled")).when(processStep).execute(context);

        StepWithContext<ProcessConfig> stepWithContext = new StepWithContext<>(processStep, context);
        assertThrows(ProcessCancelledException.class, () -> stepExecutionService.executeStep(stepWithContext));

        verify(notificationService).updateStepStatus(eq(executionId), eq(ProcessType.SECURITY_ANALYSIS), argThat(step ->
                step.getStatus() == StepStatus.CANCELED
        ));
    }

    @Test
    void executeStepShouldSkipStatusUpdateOnWorkerShutdownException() {
        UUID executionId = UUID.randomUUID();
        when(processStepType.getName()).thenReturn("TEST_STEP");
        ProcessStepExecutionContext<ProcessConfig> context = createStepExecutionContext(executionId, UUID.randomUUID(), 0);
        doThrow(new WorkerShutdownException()).when(processStep).execute(context);

        StepWithContext<ProcessConfig> stepWithContext = new StepWithContext<>(processStep, context);
        assertThrows(WorkerShutdownException.class, () -> stepExecutionService.executeStep(stepWithContext));

        verify(notificationService, times(1)).updateStepStatus(eq(executionId), eq(ProcessType.SECURITY_ANALYSIS), argThat(step ->
                step.getStatus() == StepStatus.RUNNING
        ));
        verifyNoMoreInteractions(notificationService);
    }

    @Test
    void executeStepShouldConvertToShutdownExceptionWhenShuttingDown() {
        UUID executionId = UUID.randomUUID();
        when(processStepType.getName()).thenReturn("TEST_STEP");
        ProcessStepExecutionContext<ProcessConfig> context = createStepExecutionContext(executionId, UUID.randomUUID(), 0);
        doThrow(new RuntimeException("interrupted")).when(processStep).execute(context);
        when(taskManager.isShuttingDown()).thenReturn(true);

        StepWithContext<ProcessConfig> stepWithContext = new StepWithContext<>(processStep, context);
        assertThrows(WorkerShutdownException.class, () -> stepExecutionService.executeStep(stepWithContext));

        verify(notificationService, times(1)).updateStepStatus(eq(executionId), eq(ProcessType.SECURITY_ANALYSIS), argThat(step ->
                step.getStatus() == StepStatus.RUNNING
        ));
        verifyNoMoreInteractions(notificationService);
    }

    private ProcessStepExecutionContext<ProcessConfig> createStepExecutionContext(UUID executionId, UUID processReportId, int stepOrder) {
        ProcessExecutionContext<ProcessConfig> processContext = mock(ProcessExecutionContext.class);
        when(processContext.getExecutionId()).thenReturn(executionId);
        when(processContext.getReportId()).thenReturn(processReportId);
        ProcessConfig config = mock(ProcessConfig.class);
        when(config.processType()).thenReturn(ProcessType.SECURITY_ANALYSIS);
        when(processContext.getConfig()).thenReturn(config);
        return new ProcessStepExecutionContext<>(processContext, processStepType, stepOrder);
    }
}
