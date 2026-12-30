/**
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.gridsuite.monitor.worker.server.process.securityanalysis.steps;

import com.powsybl.commons.report.ReportNode;
import com.powsybl.contingency.Contingency;
import com.powsybl.contingency.LineContingency;
import com.powsybl.iidm.network.Network;
import com.powsybl.security.LimitViolationsResult;
import com.powsybl.security.SecurityAnalysis;
import com.powsybl.security.SecurityAnalysisParameters;
import com.powsybl.security.SecurityAnalysisReport;
import com.powsybl.security.SecurityAnalysisResult;
import com.powsybl.security.SecurityAnalysisRunParameters;
import com.powsybl.security.limitreduction.LimitReduction;
import com.powsybl.security.results.PreContingencyResult;
import org.gridsuite.actions.dto.evaluation.ContingencyInfos;
import org.gridsuite.computation.dto.securityanalysis.EnrichedSecurityAnalysisResultDTO;
import org.gridsuite.computation.dto.securityanalysis.LimitViolationEnrichmentDTO;
import org.gridsuite.computation.utils.ComputationResultUtils;
import org.gridsuite.monitor.commons.types.processconfig.SecurityAnalysisConfig;
import org.gridsuite.monitor.commons.types.result.ResultType;
import org.gridsuite.monitor.worker.server.clients.SecurityAnalysisRestClient;
import org.gridsuite.monitor.worker.server.core.context.ProcessStepExecutionContext;
import org.gridsuite.monitor.worker.server.core.exceptions.ProcessCancelledException;
import org.gridsuite.monitor.worker.server.dto.parameters.securityanalysis.SecurityAnalysisInputData;
import org.gridsuite.monitor.worker.server.orchestrator.TaskManager;
import org.gridsuite.monitor.worker.server.services.SecurityAnalysisParametersService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import static com.powsybl.loadflow.LoadFlowResult.ComponentResult.Status.NO_CALCULATION;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * @author Antoine Bouhours <antoine.bouhours at rte-france.com>
 */
@ExtendWith(MockitoExtension.class)
class SecurityAnalysisRunComputationStepTest {

    @Mock
    private SecurityAnalysisRestClient securityAnalysisRestClient;

    @Mock
    private SecurityAnalysisParametersService securityAnalysisParametersService;

    @Mock
    private ProcessStepExecutionContext<SecurityAnalysisConfig> stepContext;

    @Mock
    private SecurityAnalysisConfig config;

    private SecurityAnalysisRunComputationStep runComputationStep;
    private TaskManager taskManager;
    private UUID executionId;

    private static final UUID PARAMS_UUID = UUID.randomUUID();
    private static final UUID LOADFLOW_PARAMS_UUID = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        taskManager = new TaskManager();
        executionId = UUID.randomUUID();
        taskManager.registerExecution(executionId);
        runComputationStep = new SecurityAnalysisRunComputationStep(
            securityAnalysisRestClient, securityAnalysisParametersService, taskManager);

        when(stepContext.getConfig()).thenReturn(config);
        when(config.securityAnalysisParametersUuid()).thenReturn(PARAMS_UUID);
        when(config.loadflowParametersUuid()).thenReturn(LOADFLOW_PARAMS_UUID);

        ReportNode reportNode = ReportNode.newRootReportNode()
                .withResourceBundles("i18n.reports")
                .withMessageTemplate("test")
                .build();
        when(stepContext.getReportNode()).thenReturn(reportNode);
    }

    @Test
    void executeRunSecurityAnalysis() {
        when(stepContext.getProcessExecutionId()).thenReturn(executionId);
        Network network = mock(Network.class);
        Contingency contingency = new Contingency("NHV1_NHV2_1", "NHV1_NHV2_1", List.of(new LineContingency("NHV1_NHV2_1")));
        ContingencyInfos contingencyInfo = new ContingencyInfos(contingency.getId(), contingency, Set.of("missing"), Set.of("disconnected"));
        List<LimitReduction> limitReductions = List.of(mock(LimitReduction.class));
        SecurityAnalysisInputData inputData = new SecurityAnalysisInputData(new SecurityAnalysisParameters(), List.of(contingencyInfo), "OpenLoadFlow", limitReductions);
        when(stepContext.getNetwork()).thenReturn(network);
        when(stepContext.getProcessReportId()).thenReturn(UUID.randomUUID());
        when(securityAnalysisParametersService.buildSecurityAnalysisInputData(PARAMS_UUID, LOADFLOW_PARAMS_UUID, network))
            .thenReturn(inputData);

        SecurityAnalysisResult analysisResult = mock(SecurityAnalysisResult.class);
        PreContingencyResult preContingencyResult = mock(PreContingencyResult.class);
        LimitViolationsResult limitViolationsResult = mock(LimitViolationsResult.class);
        com.powsybl.contingency.violations.LimitViolation violation = mock(com.powsybl.contingency.violations.LimitViolation.class);

        when(analysisResult.getPreContingencyResult()).thenReturn(preContingencyResult);
        when(analysisResult.getPostContingencyResults()).thenReturn(Collections.emptyList());
        when(preContingencyResult.getLimitViolationsResult()).thenReturn(limitViolationsResult);
        when(limitViolationsResult.getLimitViolations()).thenReturn(List.of(violation));

        SecurityAnalysisReport analysisReport = mock(SecurityAnalysisReport.class);
        when(analysisReport.getResult()).thenReturn(analysisResult);
        try (MockedStatic<SecurityAnalysis> securityAnalysis = mockStatic(SecurityAnalysis.class);
             MockedStatic<ComputationResultUtils> computationResultUtils = mockStatic(ComputationResultUtils.class)) {
            SecurityAnalysis.Runner runner = mock(SecurityAnalysis.Runner.class);
            securityAnalysis.when(() -> SecurityAnalysis.find("OpenLoadFlow")).thenReturn(runner);
            when(runner.runAsync(any(), any(), any(SecurityAnalysisRunParameters.class)))
                .thenReturn(CompletableFuture.completedFuture(analysisReport));

            computationResultUtils.when(() -> ComputationResultUtils.getPatlLimit(any(), any())).thenReturn(100.0);
            computationResultUtils.when(() -> ComputationResultUtils.computeLoading(any(), any())).thenReturn(50.0);
            computationResultUtils.when(() -> ComputationResultUtils.getNextLimitName(any(), any())).thenReturn("TATL");
            computationResultUtils.when(() -> ComputationResultUtils.getViolationLocationId(any(), any())).thenReturn("Location1");
            computationResultUtils.when(() -> ComputationResultUtils.calculateActualOverloadDuration(any(), any())).thenReturn(3600);
            computationResultUtils.when(() -> ComputationResultUtils.calculateUpcomingOverloadDuration(any())).thenReturn(1800);

            runComputationStep.execute(stepContext);

            verify(runner).runAsync(eq(network), eq(List.of(contingency)), argThat(runParameters ->
                    runParameters.getSecurityAnalysisParameters() == inputData.securityAnalysisParameters()
                            && runParameters.getLimitReductions() == limitReductions
                            && runParameters.getFilter() != null));
        }

        String stepType = runComputationStep.getType().getName();
        assertEquals("RUN_SA_COMPUTATION", stepType);
        assertEquals(2, stepContext.getReportNode().getChildren().size());

        verify(securityAnalysisParametersService).buildSecurityAnalysisInputData(PARAMS_UUID, LOADFLOW_PARAMS_UUID, network);
        verify(securityAnalysisRestClient).saveResult(any(UUID.class), argThat(enrichedResult -> {
            assertEquals(analysisResult, enrichedResult.getResult());
            List<LimitViolationEnrichmentDTO> preEnrichment = enrichedResult.getPreContingencyEnrichment();
            assertNotNull(preEnrichment);
            assertEquals(1, preEnrichment.size());
            assertNotNull(preEnrichment.getFirst());
            return true;
        }));
        verify(stepContext).setResultInfos(argThat(resultInfos ->
                        resultInfos.resultUUID() != null &&
                        resultInfos.resultType() == ResultType.SECURITY_ANALYSIS
        ));
    }

    @Test
    void savesNoCalculationResultWhenNoContingenciesResolve() {
        Network network = mock(Network.class);
        when(stepContext.getNetwork()).thenReturn(network);
        when(stepContext.getProcessExecutionId()).thenReturn(executionId);
        when(securityAnalysisParametersService.buildSecurityAnalysisInputData(PARAMS_UUID, LOADFLOW_PARAMS_UUID, network))
                .thenReturn(new SecurityAnalysisInputData(new SecurityAnalysisParameters(), List.of(), "OpenLoadFlow", List.of()));

        try (MockedStatic<SecurityAnalysis> securityAnalysis = mockStatic(SecurityAnalysis.class)) {
            runComputationStep.execute(stepContext);

            securityAnalysis.verifyNoInteractions();
        }

        verify(securityAnalysisRestClient).saveResult(any(UUID.class), argThat(enriched ->
                enriched.getResult().getPreContingencyResult().getStatus() == NO_CALCULATION));
        verify(stepContext).setResultInfos(any());
        assertEquals(1, stepContext.getReportNode().getChildren().size());
    }

    @Test
    void doesNotSaveEmptyResultWhenCancelledDuringParameterFetch() {
        Network network = mock(Network.class);
        when(stepContext.getNetwork()).thenReturn(network);
        when(stepContext.getProcessExecutionId()).thenReturn(executionId);
        when(securityAnalysisParametersService.buildSecurityAnalysisInputData(PARAMS_UUID, LOADFLOW_PARAMS_UUID, network))
                .thenAnswer(invocation -> {
                    taskManager.cancelTask(executionId);
                    return new SecurityAnalysisInputData(new SecurityAnalysisParameters(), List.of(), "OpenLoadFlow", List.of());
                });

        assertThrows(ProcessCancelledException.class, () -> runComputationStep.execute(stepContext));
        verify(securityAnalysisRestClient, never()).saveResult(any(), any());
        verify(stepContext, never()).setResultInfos(any());
    }

    @Test
    void executeRunSecurityAnalysisFailed() {
        Network network = mock(Network.class);
        when(stepContext.getNetwork()).thenReturn(network);
        when(securityAnalysisParametersService.buildSecurityAnalysisInputData(
            PARAMS_UUID, LOADFLOW_PARAMS_UUID, network)).thenThrow(new RuntimeException());

        assertThrows(RuntimeException.class,
            () -> runComputationStep.execute(stepContext));

        verify(securityAnalysisRestClient, never()).saveResult(any(UUID.class), any(EnrichedSecurityAnalysisResultDTO.class));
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
        runComputationStep = new SecurityAnalysisRunComputationStep(
            securityAnalysisRestClient, securityAnalysisParametersService, taskManager);
        when(stepContext.getProcessExecutionId()).thenReturn(executionId);
        Network network = mock(Network.class);
        when(stepContext.getNetwork()).thenReturn(network);
        Contingency contingency = new Contingency("c1", "c1", List.of(new LineContingency("c1")));
        when(securityAnalysisParametersService.buildSecurityAnalysisInputData(PARAMS_UUID, LOADFLOW_PARAMS_UUID, network))
            .thenReturn(new SecurityAnalysisInputData(new SecurityAnalysisParameters(),
                    List.of(new ContingencyInfos("c1", contingency, Collections.emptySet(), Collections.emptySet())),
                    "OpenLoadFlow", List.of()));
        when(taskManager.runComputation(eq(executionId), any())).thenThrow(cancellation);

        assertSame(cancellation, assertThrows(cancellation.getClass(), () -> runComputationStep.execute(stepContext)));

        assertTrue(stepContext.getReportNode().getChildren().isEmpty());
        verify(securityAnalysisRestClient, never()).saveResult(any(), any());
        verify(stepContext, never()).setResultInfos(any());
    }
}
