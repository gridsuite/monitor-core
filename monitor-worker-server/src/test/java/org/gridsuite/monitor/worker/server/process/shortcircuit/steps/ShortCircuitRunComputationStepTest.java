/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.gridsuite.monitor.worker.server.process.shortcircuit.steps;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.powsybl.commons.report.ReportNode;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.extensions.IdentifiableShortCircuitAdder;
import com.powsybl.iidm.network.test.EurostagTutorialExample1Factory;
import com.powsybl.iidm.network.test.FourSubstationsNodeBreakerFactory;
import com.powsybl.shortcircuit.BusFault;
import com.powsybl.shortcircuit.FailedFaultResult;
import com.powsybl.shortcircuit.FaultResult;
import com.powsybl.shortcircuit.ShortCircuitAnalysis;
import com.powsybl.shortcircuit.ShortCircuitAnalysisResult;
import com.powsybl.shortcircuit.ShortCircuitParameters;
import org.gridsuite.computation.dto.shortcircuit.EnrichedShortCircuitResult;
import org.gridsuite.computation.dto.shortcircuit.PreparedShortCircuitParameters;
import org.gridsuite.computation.shortcircuit.ShortCircuitPreprocessor;
import org.gridsuite.filter.IdentifierListFilter;
import org.gridsuite.filter.utils.EquipmentType;
import org.gridsuite.monitor.commons.types.processconfig.ShortCircuitConfig;
import org.gridsuite.monitor.commons.types.result.ResultType;
import org.gridsuite.monitor.worker.server.clients.FilterRestClient;
import org.gridsuite.monitor.worker.server.clients.ShortCircuitRestClient;
import org.gridsuite.monitor.worker.server.core.context.ProcessStepExecutionContext;
import org.gridsuite.monitor.worker.server.core.exceptions.ProcessStepBusinessErrorCode;
import org.gridsuite.monitor.worker.server.core.exceptions.ProcessStepBusinessException;
import org.gridsuite.monitor.worker.server.orchestrator.TaskManager;
import org.gridsuite.monitor.worker.server.process.shortcircuit.ShortCircuitStepType;
import org.gridsuite.monitor.worker.server.services.FileService;
import org.gridsuite.monitor.worker.server.services.S3Service;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.same;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ShortCircuitRunComputationStepTest {
    private static final UUID PARAMS_UUID = UUID.randomUUID();

    @Mock
    private ShortCircuitRestClient shortCircuitRestClient;
    @Mock
    private FilterRestClient filterRestClient;
    @Mock
    private ProcessStepExecutionContext<ShortCircuitConfig> stepContext;
    @Mock
    private ShortCircuitConfig config;
    @Mock
    private S3Service s3Service;
    @Spy
    private FileService fileService;

    private ShortCircuitRunComputationStep step;
    private TaskManager taskManager;
    private UUID executionId;
    private final PreparedShortCircuitParameters prepared = new PreparedShortCircuitParameters(
            "settings-provider", "native-default-solver", new ShortCircuitParameters(), Map.of());

    @BeforeEach
    void setUp() {
        taskManager = new TaskManager();
        executionId = UUID.randomUUID();
        taskManager.registerExecution(executionId);
        step = new ShortCircuitRunComputationStep(shortCircuitRestClient, filterRestClient, new ObjectMapper(), s3Service, fileService, taskManager);
        when(stepContext.getConfig()).thenReturn(config);
        when(config.shortCircuitParametersUuid()).thenReturn(PARAMS_UUID);
    }

    @Test
    void runsWithServerPreparedParametersAndStoresResult() {
        Network network = EurostagTutorialExample1Factory.create();
        when(stepContext.getNetwork()).thenReturn(network);
        when(stepContext.getProcessExecutionId()).thenReturn(executionId);
        when(shortCircuitRestClient.getPreparedParameters(PARAMS_UUID)).thenReturn(prepared);
        ShortCircuitAnalysisResult result = resultWithoutMissingData();

        try (MockedStatic<ShortCircuitAnalysis> analysis = mockStatic(ShortCircuitAnalysis.class)) {
            ShortCircuitAnalysis.Runner runner = mock(ShortCircuitAnalysis.Runner.class);
            analysis.when(() -> ShortCircuitAnalysis.find(prepared.solver())).thenReturn(runner);
            when(runner.runAsync(eq(network), any(), same(prepared.parameters()), any(), any(), any()))
                    .thenReturn(CompletableFuture.completedFuture(result));

            step.execute(stepContext);

            verify(runner).runAsync(eq(network), any(), same(prepared.parameters()), any(), any(), any());
        }

        verify(shortCircuitRestClient).getPreparedParameters(PARAMS_UUID);
        verify(shortCircuitRestClient).saveEnrichedResult(any(UUID.class),
                argThat((EnrichedShortCircuitResult enriched) -> enriched.result() == result && enriched.busId() == null));
        verify(stepContext).setResultInfos(org.mockito.ArgumentMatchers.argThat(info -> info.resultType() == ResultType.SHORT_CIRCUIT));
        assertEquals("RUN_SC_COMPUTATION", step.getType().getName());
    }

    @Test
    void rejectsAllBusResultsWithoutShortCircuitData() {
        Network network = EurostagTutorialExample1Factory.create();
        when(stepContext.getNetwork()).thenReturn(network);
        when(stepContext.getProcessExecutionId()).thenReturn(executionId);
        when(shortCircuitRestClient.getPreparedParameters(PARAMS_UUID)).thenReturn(prepared);
        ShortCircuitAnalysisResult result = new ShortCircuitAnalysisResult(List.of(
                new FailedFaultResult(new BusFault("bus1", "bus1"), FaultResult.Status.NO_SHORT_CIRCUIT_DATA)));

        try (MockedStatic<ShortCircuitAnalysis> analysis = mockStatic(ShortCircuitAnalysis.class)) {
            ShortCircuitAnalysis.Runner runner = mock(ShortCircuitAnalysis.Runner.class);
            analysis.when(() -> ShortCircuitAnalysis.find(prepared.solver())).thenReturn(runner);
            when(runner.runAsync(eq(network), any(), same(prepared.parameters()), any(), any(), any()))
                    .thenReturn(CompletableFuture.completedFuture(result));

            ProcessStepBusinessException exception = assertThrows(ProcessStepBusinessException.class, () -> step.execute(stepContext));
            assertEquals(ProcessStepBusinessErrorCode.SHORT_CIRCUIT_MISSING_EXTENSION_DATA, exception.getBusinessErrorCode());
        }

        ArgumentCaptor<UUID> resultUuid = ArgumentCaptor.forClass(UUID.class);
        verify(shortCircuitRestClient).saveEnrichedResult(resultUuid.capture(),
                argThat((EnrichedShortCircuitResult enriched) -> enriched.result() == result && enriched.busId() == null));
        verify(stepContext).setResultInfos(argThat(info -> info.resultUUID().equals(resultUuid.getValue()) && info.resultType() == ResultType.SHORT_CIRCUIT));
    }

    @Test
    void resolvesNodeClusterBusbarToBusViewFault() {
        Network network = FourSubstationsNodeBreakerFactory.create();
        var busbar = network.getBusbarSection("S1VL1_BBS");
        String busId = busbar.getTerminal().getBusView().getBus().getId();
        UUID filterId = UUID.randomUUID();
        var filter = new IdentifierListFilter(EquipmentType.BUSBAR_SECTION, Set.of(busbar.getId()));
        var parameters = new PreparedShortCircuitParameters("Courcirc", "native-default-solver", new ShortCircuitParameters(),
                Map.of(ShortCircuitPreprocessor.NODE_CLUSTER_FILTER_IDS, "[{\"filterId\":\"" + filterId + "\"}]"));
        when(stepContext.getNetwork()).thenReturn(network);
        when(stepContext.getProcessExecutionId()).thenReturn(executionId);
        when(shortCircuitRestClient.getPreparedParameters(PARAMS_UUID)).thenReturn(parameters);
        when(filterRestClient.getStandaloneFilters(List.of(filterId))).thenReturn(Map.of(filterId, filter));
        ShortCircuitAnalysisResult result = resultWithoutMissingData();

        try (MockedStatic<ShortCircuitAnalysis> analysis = mockStatic(ShortCircuitAnalysis.class)) {
            ShortCircuitAnalysis.Runner runner = mock(ShortCircuitAnalysis.Runner.class);
            analysis.when(() -> ShortCircuitAnalysis.find(parameters.solver())).thenReturn(runner);
            when(runner.runAsync(eq(network), any(), same(parameters.parameters()), any(), any(), any()))
                    .thenReturn(CompletableFuture.completedFuture(result));

            step.execute(stepContext);

            verify(runner).runAsync(eq(network), argThat(faults -> faults.size() == 1 && faults.getFirst().getId().equals(busId)),
                    same(parameters.parameters()), any(), any(), any());
        }
    }

    @Test
    void continuesWhenNodeClusterFilterServiceFails() {
        UUID filterId = UUID.randomUUID();
        var parameters = new PreparedShortCircuitParameters("Courcirc", "native-default-solver", new ShortCircuitParameters(),
                Map.of(ShortCircuitPreprocessor.NODE_CLUSTER_FILTER_IDS, "[{\"filterId\":\"" + filterId + "\"}]"));
        Network network = EurostagTutorialExample1Factory.create();
        when(stepContext.getNetwork()).thenReturn(network);
        when(stepContext.getProcessExecutionId()).thenReturn(executionId);
        when(shortCircuitRestClient.getPreparedParameters(PARAMS_UUID)).thenReturn(parameters);
        when(filterRestClient.getStandaloneFilters(List.of(filterId))).thenThrow(new IllegalStateException("filter service unavailable"));
        ShortCircuitAnalysisResult result = resultWithoutMissingData();

        try (MockedStatic<ShortCircuitAnalysis> analysis = mockStatic(ShortCircuitAnalysis.class)) {
            ShortCircuitAnalysis.Runner runner = mock(ShortCircuitAnalysis.Runner.class);
            analysis.when(() -> ShortCircuitAnalysis.find(parameters.solver())).thenReturn(runner);
            when(runner.runAsync(eq(network), any(), same(parameters.parameters()), any(), any(), any()))
                    .thenReturn(CompletableFuture.completedFuture(result));

            step.execute(stepContext);

            verify(runner).runAsync(eq(network), any(), same(parameters.parameters()), any(), any(), any());
        }
        verify(shortCircuitRestClient).saveEnrichedResult(any(), any());
    }

    @Test
    void missingNodeClusterFilterIsIgnoredLikeNativeServer() {
        UUID filterId = UUID.randomUUID();
        Network network = EurostagTutorialExample1Factory.create();
        var parameters = new PreparedShortCircuitParameters("Courcirc", "native-default-solver", new ShortCircuitParameters(),
                Map.of(ShortCircuitPreprocessor.NODE_CLUSTER_FILTER_IDS, "[{\"filterId\":\"" + filterId + "\"}]"));
        when(stepContext.getNetwork()).thenReturn(network);
        when(stepContext.getProcessExecutionId()).thenReturn(executionId);
        when(shortCircuitRestClient.getPreparedParameters(PARAMS_UUID)).thenReturn(parameters);
        when(filterRestClient.getStandaloneFilters(List.of(filterId))).thenReturn(Map.of());
        ShortCircuitAnalysisResult result = resultWithoutMissingData();

        try (MockedStatic<ShortCircuitAnalysis> analysis = mockStatic(ShortCircuitAnalysis.class)) {
            ShortCircuitAnalysis.Runner runner = mock(ShortCircuitAnalysis.Runner.class);
            analysis.when(() -> ShortCircuitAnalysis.find(parameters.solver())).thenReturn(runner);
            when(runner.runAsync(eq(network), any(), same(parameters.parameters()), any(), any(), any()))
                    .thenReturn(CompletableFuture.completedFuture(result));

            step.execute(stepContext);

            verify(runner).runAsync(eq(network), argThat(faults -> faults.size() == network.getBusView().getBusStream().count()),
                    same(parameters.parameters()), any(), any(), any());
        }
    }

    @Test
    void reportsInconsistentVoltageLevelsWithBusinessCode() {
        Network network = EurostagTutorialExample1Factory.create();
        network.getVoltageLevelStream().findFirst().orElseThrow()
                .newExtension(IdentifiableShortCircuitAdder.class).withIpMin(30.0).withIpMax(20.0).add();
        when(stepContext.getNetwork()).thenReturn(network);
        when(shortCircuitRestClient.getPreparedParameters(PARAMS_UUID)).thenReturn(prepared);
        ReportNode reportNode = ReportNode.newRootReportNode()
                .withAllResourceBundlesFromClasspath()
                .withMessageTemplate("test")
                .build();
        when(stepContext.getReportNode()).thenReturn(reportNode);

        ProcessStepBusinessException exception = assertThrows(ProcessStepBusinessException.class, () -> step.execute(stepContext));

        assertEquals(ProcessStepBusinessErrorCode.SHORT_CIRCUIT_INCONSISTENT_VOLTAGE_LEVELS, exception.getBusinessErrorCode());
        verify(shortCircuitRestClient, never()).saveEnrichedResult(any(), any());
    }

    @Test
    void uploadsDebugFilesAfterRun() throws Exception {
        Network network = EurostagTutorialExample1Factory.create();
        when(stepContext.getNetwork()).thenReturn(network);
        when(stepContext.getProcessExecutionId()).thenReturn(executionId);
        when(stepContext.getDebugFileLocation()).thenReturn("debug/file/location");
        when(stepContext.getProcessStepType()).thenReturn(ShortCircuitStepType.RUN_SC_COMPUTATION);
        when(stepContext.getStepOrder()).thenReturn(3);
        when(shortCircuitRestClient.getPreparedParameters(PARAMS_UUID)).thenReturn(prepared);
        ShortCircuitAnalysisResult result = resultWithoutMissingData();
        try (MockedStatic<ShortCircuitAnalysis> analysis = mockStatic(ShortCircuitAnalysis.class)) {
            ShortCircuitAnalysis.Runner runner = mock(ShortCircuitAnalysis.Runner.class);
            analysis.when(() -> ShortCircuitAnalysis.find(prepared.solver())).thenReturn(runner);
            when(runner.runAsync(eq(network), any(), same(prepared.parameters()), any(), any(), any()))
                    .thenReturn(CompletableFuture.completedFuture(result));

            step.execute(stepContext);

            verify(s3Service).compressAndUploadToS3(any(), eq("debug/file/location/RUN_SC_COMPUTATION_3/debug.zip"), eq("debug.zip"));
            assertTrue(prepared.parameters().getDebugDir() != null);
        }
    }

    @Test
    void doesNotSaveWhenTheServerParameterEndpointFails() {
        when(stepContext.getNetwork()).thenReturn(EurostagTutorialExample1Factory.create());
        when(shortCircuitRestClient.getPreparedParameters(PARAMS_UUID)).thenThrow(new RuntimeException("server unavailable"));

        assertThrows(RuntimeException.class, () -> step.execute(stepContext));

        verify(shortCircuitRestClient, never()).saveEnrichedResult(any(), any());
    }

    @Test
    void propagatesComputationCancellation() {
        TaskManager cancelledTaskManager = mock(TaskManager.class);
        step = new ShortCircuitRunComputationStep(shortCircuitRestClient, filterRestClient, new ObjectMapper(), s3Service, fileService, cancelledTaskManager);
        when(stepContext.getNetwork()).thenReturn(EurostagTutorialExample1Factory.create());
        when(stepContext.getProcessExecutionId()).thenReturn(executionId);
        when(shortCircuitRestClient.getPreparedParameters(PARAMS_UUID)).thenReturn(prepared);
        CancellationException cancellation = new CancellationException("Computation canceled");
        when(cancelledTaskManager.runComputation(eq(executionId), any())).thenThrow(cancellation);

        assertSame(cancellation, assertThrows(CancellationException.class, () -> step.execute(stepContext)));
        verify(shortCircuitRestClient, never()).saveEnrichedResult(any(), any());
    }

    private static ShortCircuitAnalysisResult resultWithoutMissingData() {
        ShortCircuitAnalysisResult result = mock(ShortCircuitAnalysisResult.class);
        when(result.getFaultResults()).thenReturn(List.<FaultResult>of());
        return result;
    }
}
