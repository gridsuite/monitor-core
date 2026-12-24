/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.gridsuite.monitor.worker.server.process.pccmin.steps;

import com.powsybl.commons.report.ReportNode;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.test.EurostagTutorialExample1Factory;
import com.powsybl.shortcircuit.FaultResult;
import com.powsybl.shortcircuit.ShortCircuitParameters;
import org.gridsuite.filter.dto.identifierlistfilter.IdentifiableAttributes;
import org.gridsuite.monitor.commons.types.processconfig.PccMinConfig;
import org.gridsuite.monitor.commons.types.result.ResultType;
import org.gridsuite.monitor.worker.server.clients.PccMinRestClient;
import org.gridsuite.monitor.worker.server.clients.ShortCircuitRestClient;
import org.gridsuite.monitor.worker.server.core.context.ProcessStepExecutionContext;
import org.gridsuite.monitor.worker.server.core.exceptions.ProcessCancelledException;
import org.gridsuite.monitor.worker.server.dto.parameters.shortcircuit.ShortCircuitParametersInfos;
import org.gridsuite.monitor.worker.server.orchestrator.TaskManager;
import org.gridsuite.monitor.worker.server.process.pccmin.PccMinStepType;
import org.gridsuite.monitor.worker.server.services.FileService;
import org.gridsuite.monitor.worker.server.services.FilterService;
import org.gridsuite.monitor.worker.server.services.PccMinService;
import org.gridsuite.monitor.worker.server.services.S3Service;
import org.gridsuite.monitor.worker.server.services.ShortCircuitParametersService;
import org.gridsuite.powsybl.extras.scpmin.api.ScpMinProvider;
import org.gridsuite.powsybl.extras.scpmin.api.dto.ScpMinResult;
import org.gridsuite.powsybl.extras.scpmin.api.dto.SingleScpMinResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;

import static org.gridsuite.powsybl.extras.scpmin.api.ScpMinProvider.find;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * @author Khouloud Kessemtini <khouloud.kessemtini at rte-france.com>
 */
@ExtendWith(MockitoExtension.class)
class PccMinRunComputationStepTest {

    @Mock
    private ShortCircuitParametersService shortCircuitParametersService;

    @Mock
    private ShortCircuitRestClient shortCircuitRestClient;

    @Mock
    private PccMinRestClient pccMinRestClient;

    @Mock
    private PccMinService pccMinService;

    @Mock
    private FilterService filterService;

    @Mock
    private S3Service s3Service;

    @Spy
    private FileService fileService;

    @Mock
    private ProcessStepExecutionContext<PccMinConfig> stepContext;

    private static final UUID SHORT_CIRCUIT_PARAMS_UUID = UUID.randomUUID();
    private static final UUID PCC_MIN_PARAMS_UUID = UUID.randomUUID();
    private static final String SC_PROVIDER = "ShortCircuit-provider";
    private static final String PCC_MIN_PROVIDER = "PccMin-provider";

    private PccMinRunComputationStep runComputationStep;
    private TaskManager taskManager;
    private UUID executionId;

    @BeforeEach
    void setUp() {
        taskManager = new TaskManager();
        executionId = UUID.randomUUID();
        taskManager.registerExecution(executionId);
        runComputationStep = new PccMinRunComputationStep(
            shortCircuitParametersService, shortCircuitRestClient, pccMinRestClient, pccMinService,
            filterService, s3Service, fileService, taskManager, SC_PROVIDER, PCC_MIN_PROVIDER);
    }

    private PccMinConfig configWithWatchedGenerators(List<UUID> watchedGenerators) {
        PccMinConfig config = mock(PccMinConfig.class);
        lenient().when(config.shortCircuitParametersUuid()).thenReturn(SHORT_CIRCUIT_PARAMS_UUID);
        lenient().when(config.pccMinParametersUuid()).thenReturn(PCC_MIN_PARAMS_UUID);
        lenient().when(config.watchedGenerators()).thenReturn(watchedGenerators);
        return config;
    }

    private void mockShortCircuitParameters(Network network, ShortCircuitParameters commonParameters) {
        ShortCircuitParametersInfos parametersInfos = ShortCircuitParametersInfos.builder()
            .commonParameters(commonParameters)
            .provider(SC_PROVIDER)
            .specificParametersPerProvider(Map.of(SC_PROVIDER, Collections.emptyMap()))
            .build();
        when(shortCircuitRestClient.getParameters(SHORT_CIRCUIT_PARAMS_UUID)).thenReturn(parametersInfos);
        when(shortCircuitParametersService.buildParameters(parametersInfos, SC_PROVIDER, Collections.emptyMap()))
            .thenReturn(commonParameters);
    }

    @Test
    void executeShouldSaveResultWhenBusesFound() {
        Network network = EurostagTutorialExample1Factory.create();
        ShortCircuitParameters commonParameters = new ShortCircuitParameters();
        PccMinConfig config = configWithWatchedGenerators(List.of());

        when(stepContext.getConfig()).thenReturn(config);
        when(stepContext.getNetwork()).thenReturn(network);
        when(stepContext.getProcessExecutionId()).thenReturn(executionId);
        mockShortCircuitParameters(network, commonParameters);

        List<String> busesIds = List.of("BUS_1");
        when(pccMinService.extractBusesIdsFromVoltageLevels(network, PCC_MIN_PARAMS_UUID)).thenReturn(busesIds);

        SingleScpMinResult singleResult = new SingleScpMinResult("BUS_1", 100.0, 1.0, "line1", 1.0, 2.0);
        ScpMinResult scpMinResult = new ScpMinResult(List.of(singleResult), FaultResult.Status.SUCCESS);

        try (MockedStatic<ScpMinProvider> scpMinProviderMock = mockStatic(ScpMinProvider.class)) {
            ScpMinProvider provider = mock(ScpMinProvider.class);
            scpMinProviderMock.when(() -> find(PCC_MIN_PROVIDER)).thenReturn(provider);
            when(provider.runAsync(eq(network), eq(busesIds), same(commonParameters), any(), any()))
                .thenReturn(CompletableFuture.completedFuture(scpMinResult));

            runComputationStep.execute(stepContext);

            verify(provider).runAsync(eq(network), eq(busesIds), same(commonParameters), any(), any());
        }

        verify(pccMinRestClient).saveResult(any(UUID.class), argThat(result ->
            result.getStatus() == FaultResult.Status.SUCCESS &&
                result.getResults().equals(List.of(singleResult))));
        verify(stepContext).setResultInfos(argThat(resultInfos ->
            resultInfos.resultUUID() != null && resultInfos.resultType() == ResultType.PCC_MIN));
        assertEquals("RUN_PCC_MIN_COMPUTATION", runComputationStep.getType().getName());
    }

    @Test
    void executeShouldFilterResultsByWatchedGenerators() {
        Network network = EurostagTutorialExample1Factory.create();
        ShortCircuitParameters commonParameters = new ShortCircuitParameters();
        UUID watchedGeneratorFilterUuid = UUID.randomUUID();
        PccMinConfig config = configWithWatchedGenerators(List.of(watchedGeneratorFilterUuid));

        when(stepContext.getConfig()).thenReturn(config);
        when(stepContext.getNetwork()).thenReturn(network);
        when(stepContext.getProcessExecutionId()).thenReturn(executionId);
        mockShortCircuitParameters(network, commonParameters);

        List<String> busesIds = List.of("BUS_1");
        when(pccMinService.extractBusesIdsFromVoltageLevels(network, PCC_MIN_PARAMS_UUID)).thenReturn(busesIds);
        when(filterService.evaluateFilter(network, watchedGeneratorFilterUuid))
            .thenReturn(List.of(new IdentifiableAttributes("GEN", com.powsybl.iidm.network.IdentifiableType.GENERATOR, null)));

        String busId = network.getGenerator("GEN").getTerminal().getBusView().getBus().getId();
        SingleScpMinResult matchingResult = new SingleScpMinResult(busId, 100.0, 1.0, "line1", 1.0, 2.0);
        SingleScpMinResult otherResult = new SingleScpMinResult("OTHER_BUS", 50.0, 0.5, "line2", 0.5, 1.0);
        ScpMinResult scpMinResult = new ScpMinResult(List.of(matchingResult, otherResult), FaultResult.Status.SUCCESS);

        try (MockedStatic<ScpMinProvider> scpMinProviderMock = mockStatic(ScpMinProvider.class)) {
            ScpMinProvider provider = mock(ScpMinProvider.class);
            scpMinProviderMock.when(() -> find(PCC_MIN_PROVIDER)).thenReturn(provider);
            when(provider.runAsync(eq(network), eq(busesIds), same(commonParameters), any(), any()))
                .thenReturn(CompletableFuture.completedFuture(scpMinResult));

            runComputationStep.execute(stepContext);
        }

        verify(pccMinRestClient).saveResult(any(UUID.class), argThat(result ->
            result.getResults().equals(List.of(matchingResult))));
    }

    @Test
    void executeShouldSaveFailureWhenNoBusesFound() {
        Network network = EurostagTutorialExample1Factory.create();
        ShortCircuitParameters commonParameters = new ShortCircuitParameters();
        PccMinConfig config = configWithWatchedGenerators(List.of());

        when(stepContext.getConfig()).thenReturn(config);
        when(stepContext.getNetwork()).thenReturn(network);
        mockShortCircuitParameters(network, commonParameters);
        ReportNode reportNode = ReportNode.newRootReportNode()
            .withResourceBundles("i18n.reports")
            .withMessageTemplate("test")
            .build();
        when(stepContext.getReportNode()).thenReturn(reportNode);

        when(pccMinService.extractBusesIdsFromVoltageLevels(network, PCC_MIN_PARAMS_UUID)).thenReturn(List.of());

        runComputationStep.execute(stepContext);

        verify(pccMinRestClient).saveResult(any(UUID.class), argThat(result ->
            result.getStatus() == FaultResult.Status.FAILURE && result.getResults().isEmpty()));
        verify(stepContext).setResultInfos(any());
        verifyNoInteractions(filterService);
    }

    @Test
    void executeShouldNotCallExtractBusesWhenPccMinParametersUuidIsNull() {
        Network network = EurostagTutorialExample1Factory.create();
        ShortCircuitParameters commonParameters = new ShortCircuitParameters();
        PccMinConfig config = mock(PccMinConfig.class);
        when(config.shortCircuitParametersUuid()).thenReturn(SHORT_CIRCUIT_PARAMS_UUID);
        when(config.pccMinParametersUuid()).thenReturn(null);
        when(config.watchedGenerators()).thenReturn(List.of());

        when(stepContext.getConfig()).thenReturn(config);
        when(stepContext.getNetwork()).thenReturn(network);
        mockShortCircuitParameters(network, commonParameters);
        ReportNode reportNode = ReportNode.newRootReportNode()
            .withResourceBundles("i18n.reports")
            .withMessageTemplate("test")
            .build();
        when(stepContext.getReportNode()).thenReturn(reportNode);

        runComputationStep.execute(stepContext);

        verify(pccMinService, never()).extractBusesIdsFromVoltageLevels(any(), any());
        verify(pccMinRestClient).saveResult(any(UUID.class), argThat(result ->
            result.getStatus() == FaultResult.Status.FAILURE));
    }

    @Test
    void executeShouldSaveFailureResultWhenComputationStatusIsNotSuccess() {
        Network network = EurostagTutorialExample1Factory.create();
        ShortCircuitParameters commonParameters = new ShortCircuitParameters();
        PccMinConfig config = configWithWatchedGenerators(List.of());

        when(stepContext.getConfig()).thenReturn(config);
        when(stepContext.getNetwork()).thenReturn(network);
        when(stepContext.getProcessExecutionId()).thenReturn(executionId);
        mockShortCircuitParameters(network, commonParameters);

        List<String> busesIds = List.of("BUS_1");
        when(pccMinService.extractBusesIdsFromVoltageLevels(network, PCC_MIN_PARAMS_UUID)).thenReturn(busesIds);

        ScpMinResult scpMinResult = new ScpMinResult(List.of(), FaultResult.Status.FAILURE);

        try (MockedStatic<ScpMinProvider> scpMinProviderMock = mockStatic(ScpMinProvider.class)) {
            ScpMinProvider provider = mock(ScpMinProvider.class);
            scpMinProviderMock.when(() -> find(PCC_MIN_PROVIDER)).thenReturn(provider);
            when(provider.runAsync(eq(network), eq(busesIds), same(commonParameters), any(), any()))
                .thenReturn(CompletableFuture.completedFuture(scpMinResult));

            runComputationStep.execute(stepContext);
        }

        verify(pccMinRestClient).saveResult(any(UUID.class), argThat(result ->
            result.getStatus() == FaultResult.Status.FAILURE));
        verify(stepContext).setResultInfos(any());
    }

    @Test
    void executeWithDebugShouldUploadDebugFiles() {
        Network network = EurostagTutorialExample1Factory.create();
        ShortCircuitParameters commonParameters = new ShortCircuitParameters();
        PccMinConfig config = configWithWatchedGenerators(List.of());

        when(stepContext.getConfig()).thenReturn(config);
        when(stepContext.getNetwork()).thenReturn(network);
        when(stepContext.getProcessExecutionId()).thenReturn(executionId);
        mockShortCircuitParameters(network, commonParameters);

        String debugFileLocation = "debug/file/location";
        when(stepContext.getDebugFileLocation()).thenReturn(debugFileLocation);
        when(stepContext.getProcessStepType()).thenReturn(PccMinStepType.RUN_PCC_MIN_COMPUTATION);
        when(stepContext.getStepOrder()).thenReturn(3);

        List<String> busesIds = List.of("BUS_1");
        when(pccMinService.extractBusesIdsFromVoltageLevels(network, PCC_MIN_PARAMS_UUID)).thenReturn(busesIds);

        ScpMinResult scpMinResult = new ScpMinResult(List.of(), FaultResult.Status.SUCCESS);

        try {
            doAnswer(invocation -> {
                Path debugDir = invocation.getArgument(0);
                assertTrue(Files.isDirectory(debugDir));
                return null;
            }).when(s3Service).compressAndUploadToS3(
                any(), eq(debugFileLocation + "/RUN_PCC_MIN_COMPUTATION_3/debug.zip"), eq("debug.zip"));
        } catch (IOException e) {
            throw new RuntimeException(e);
        }

        try (MockedStatic<ScpMinProvider> scpMinProviderMock = mockStatic(ScpMinProvider.class)) {
            ScpMinProvider provider = mock(ScpMinProvider.class);
            scpMinProviderMock.when(() -> find(PCC_MIN_PROVIDER)).thenReturn(provider);
            when(provider.runAsync(eq(network), eq(busesIds), same(commonParameters), any(), any()))
                .thenReturn(CompletableFuture.completedFuture(scpMinResult));

            runComputationStep.execute(stepContext);
        }

        Path tempDebugDir = Path.of(commonParameters.getDebugDir());
        assertFalse(Files.exists(tempDebugDir));
        assertTrue(Files.isDirectory(tempDebugDir.getParent()));
        try {
            verify(s3Service).compressAndUploadToS3(
                tempDebugDir, debugFileLocation + "/RUN_PCC_MIN_COMPUTATION_3/debug.zip", "debug.zip");
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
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
        TaskManager mockedTaskManager = mock(TaskManager.class);
        runComputationStep = new PccMinRunComputationStep(
            shortCircuitParametersService, shortCircuitRestClient, pccMinRestClient, pccMinService,
            filterService, s3Service, fileService, mockedTaskManager, SC_PROVIDER, PCC_MIN_PROVIDER);

        Network network = EurostagTutorialExample1Factory.create();
        ShortCircuitParameters commonParameters = new ShortCircuitParameters();
        PccMinConfig config = configWithWatchedGenerators(List.of());

        when(stepContext.getConfig()).thenReturn(config);
        when(stepContext.getNetwork()).thenReturn(network);
        when(stepContext.getProcessExecutionId()).thenReturn(executionId);
        mockShortCircuitParameters(network, commonParameters);

        List<String> busesIds = List.of("BUS_1");
        when(pccMinService.extractBusesIdsFromVoltageLevels(network, PCC_MIN_PARAMS_UUID)).thenReturn(busesIds);
        when(mockedTaskManager.runComputation(eq(executionId), any())).thenThrow(cancellation);

        assertSame(cancellation, assertThrows(cancellation.getClass(), () -> runComputationStep.execute(stepContext)));

        verify(pccMinRestClient, never()).saveResult(any(), any());
        verify(stepContext, never()).setResultInfos(any());
    }

    @Test
    void executeShouldThrowWhenShortCircuitParametersRetrievalFails() {
        Network network = EurostagTutorialExample1Factory.create();
        PccMinConfig config = configWithWatchedGenerators(List.of());

        when(stepContext.getConfig()).thenReturn(config);
        when(stepContext.getNetwork()).thenReturn(network);
        when(shortCircuitRestClient.getParameters(SHORT_CIRCUIT_PARAMS_UUID)).thenThrow(new RuntimeException("boom"));

        assertThrows(RuntimeException.class, () -> runComputationStep.execute(stepContext));

        verify(pccMinRestClient, never()).saveResult(any(), any());
        verify(stepContext, never()).setResultInfos(any());
    }
}
