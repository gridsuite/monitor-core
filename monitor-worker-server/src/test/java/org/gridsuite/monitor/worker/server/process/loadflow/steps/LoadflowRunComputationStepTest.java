/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.gridsuite.monitor.worker.server.process.loadflow.steps;

import com.powsybl.commons.report.ReportNode;
import com.powsybl.iidm.network.Network;
import com.powsybl.loadflow.LoadFlow;
import com.powsybl.loadflow.LoadFlowParameters;
import com.powsybl.loadflow.LoadFlowResult;
import com.powsybl.loadflow.LoadFlowRunParameters;
import org.gridsuite.computation.dto.loadflow.EnrichedLoadFlowResult;
import org.gridsuite.computation.dto.loadflow.PreparedLoadFlowParameters;
import org.gridsuite.computation.loadflow.LoadFlowPostprocessor;
import org.gridsuite.monitor.commons.types.processconfig.LoadFlowConfig;
import org.gridsuite.monitor.commons.types.result.ResultType;
import org.gridsuite.monitor.worker.server.clients.LoadFlowRestClient;
import org.gridsuite.monitor.worker.server.core.context.ProcessStepExecutionContext;
import org.gridsuite.monitor.worker.server.core.exceptions.ProcessCancelledException;
import org.gridsuite.monitor.worker.server.orchestrator.TaskManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.*;

/**
 * @author Caroline Jeandat {@literal <caroline.jeandat at rte-france.com>}
 */
@ExtendWith(MockitoExtension.class)
class LoadflowRunComputationStepTest {
    @Mock
    private LoadFlowRestClient loadFlowRestClient;

    @Mock
    private ProcessStepExecutionContext<LoadFlowConfig> stepContext;

    @Mock
    private LoadFlowConfig config;

    private LoadflowRunComputationStep runComputationStep;
    private UUID executionId;

    private static final UUID PARAMS_UUID = UUID.randomUUID();
    private static final UUID RESULT_UUID = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        TaskManager taskManager = new TaskManager();
        executionId = UUID.randomUUID();
        taskManager.registerExecution(executionId);
        runComputationStep = new LoadflowRunComputationStep(loadFlowRestClient, taskManager);

        when(stepContext.getConfig()).thenReturn(config);
        when(config.loadflowParametersUuid()).thenReturn(PARAMS_UUID);

        ReportNode reportNode = ReportNode.newRootReportNode()
            .withResourceBundles("i18n.reports")
            .withMessageTemplate("test")
            .build();
        when(stepContext.getReportNode()).thenReturn(reportNode);
    }

    @Test
    void executeRunLoadflowWithProvider() {
        when(stepContext.getProcessExecutionId()).thenReturn(executionId);
        Network network = mock(Network.class);
        PreparedLoadFlowParameters loadflowParameters = new PreparedLoadFlowParameters("TEST_PROVIDER",
                new LoadFlowParameters().setTransformerVoltageControlOn(true));

        when(stepContext.getNetwork()).thenReturn(network);
        when(loadFlowRestClient.getPreparedParameters(PARAMS_UUID)).thenReturn(loadflowParameters);
        when(loadFlowRestClient.saveEnrichedResult(any(EnrichedLoadFlowResult.class))).thenReturn(RESULT_UUID);

        LoadFlowResult loadFlowResult = mock(LoadFlowResult.class);
        EnrichedLoadFlowResult enrichedResult = new EnrichedLoadFlowResult(loadFlowResult, List.of(), List.of(), List.of(), Map.of());
        try (MockedStatic<LoadFlow> loadFlow = mockStatic(LoadFlow.class);
             MockedStatic<LoadFlowPostprocessor> postprocessor = mockStatic(LoadFlowPostprocessor.class)) {
            postprocessor.when(() -> LoadFlowPostprocessor.process(eq(loadFlowResult), eq(network),
                    eq(loadflowParameters.parameters()), isNull(), isNull())).thenReturn(enrichedResult);
            LoadFlow.Runner runner = mock(LoadFlow.Runner.class);
            loadFlow.when(() -> LoadFlow.find("TEST_PROVIDER")).thenReturn(runner);
            when(runner.runAsync(any(), any(LoadFlowRunParameters.class)))
                .thenReturn(CompletableFuture.completedFuture(loadFlowResult));

            runComputationStep.execute(stepContext);

            verify(runner).runAsync(eq(network), argThat((LoadFlowRunParameters params) ->
                    params.getLoadFlowParameters() == loadflowParameters.parameters()
                            && !params.getLoadFlowParameters().isTransformerVoltageControlOn()));
        }

        String stepType = runComputationStep.getType().getName();
        assertEquals("RUN_LF_COMPUTATION", stepType);

        verify(loadFlowRestClient).getPreparedParameters(PARAMS_UUID);
        verify(loadFlowRestClient).saveEnrichedResult(enrichedResult);
        verify(stepContext).setResultInfos(argThat(resultInfos ->
            resultInfos.resultUUID() != null &&
                resultInfos.resultType() == ResultType.LOADFLOW
        ));
    }

    @Test
    void executeRunLoadflowFailed() {
        Network network = mock(Network.class);
        when(stepContext.getNetwork()).thenReturn(network);
        when(loadFlowRestClient.getPreparedParameters(any(UUID.class))).thenThrow(new RuntimeException());

        assertThrows(RuntimeException.class,
            () -> runComputationStep.execute(stepContext));

        verify(loadFlowRestClient, never()).saveResult(any());
        verify(loadFlowRestClient, never()).saveEnrichedResult(any());
        verify(stepContext, never()).setResultInfos(any());
    }

    @Test
    void executeCanceledComputationDoesNotReportFailure() {
        assertCancellationDoesNotReportFailure(new CancellationException("Computation canceled"));
    }

    @Test
    void executeCanceledProcessDoesNotReportFailure() {
        assertCancellationDoesNotReportFailure(new ProcessCancelledException("Execution canceled"));
    }

    private void assertCancellationDoesNotReportFailure(RuntimeException cancellation) {
        TaskManager taskManager = mock(TaskManager.class);
        runComputationStep = new LoadflowRunComputationStep(loadFlowRestClient, taskManager);
        when(stepContext.getProcessExecutionId()).thenReturn(executionId);
        Network network = mock(Network.class);
        when(stepContext.getNetwork()).thenReturn(network);
        when(loadFlowRestClient.getPreparedParameters(PARAMS_UUID)).thenReturn(
                new PreparedLoadFlowParameters("TEST_PROVIDER", new LoadFlowParameters()));
        when(taskManager.runComputation(eq(executionId), any())).thenThrow(cancellation);

        assertSame(cancellation, assertThrows(cancellation.getClass(), () -> runComputationStep.execute(stepContext)));

        assertTrue(stepContext.getReportNode().getChildren().isEmpty());
        verify(loadFlowRestClient, never()).saveResult(any());
        verify(loadFlowRestClient, never()).saveEnrichedResult(any());
        verify(stepContext, never()).setResultInfos(any());
    }
}
