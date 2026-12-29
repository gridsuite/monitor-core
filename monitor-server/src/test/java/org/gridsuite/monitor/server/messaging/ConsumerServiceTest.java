/**
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.gridsuite.monitor.server.messaging;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.gridsuite.monitor.commons.types.messaging.MessageType;
import org.gridsuite.monitor.commons.types.messaging.ProcessExecutionStatusUpdate;
import org.gridsuite.monitor.commons.types.messaging.ProcessExecutionStep;
import org.gridsuite.monitor.commons.types.messaging.ProcessRunMessage;
import org.gridsuite.monitor.commons.types.processconfig.LoadFlowConfig;
import org.gridsuite.monitor.commons.types.processconfig.SecurityAnalysisConfig;
import org.gridsuite.monitor.commons.types.processconfig.ShortCircuitConfig;
import org.gridsuite.monitor.commons.types.processexecution.ProcessStatus;
import org.gridsuite.monitor.commons.types.processexecution.ProcessType;
import org.gridsuite.monitor.commons.types.processexecution.StepStatus;
import org.gridsuite.monitor.server.services.metrics.MonitorNotificationMetricsService;
import org.gridsuite.monitor.server.services.processexecution.AutomaticProcessExecutionService;
import org.gridsuite.monitor.server.services.processexecution.ProcessExecutionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.Message;
import org.springframework.messaging.support.GenericMessage;
import org.springframework.messaging.support.MessageBuilder;

import java.io.UncheckedIOException;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * @author Antoine Bouhours <antoine.bouhours at rte-france.com>
 */
@ExtendWith(MockitoExtension.class)
class ConsumerServiceTest {

    @Mock
    private ProcessExecutionService processExecutionService;
    @Mock
    private AutomaticProcessExecutionService automaticProcessExecutionService;
    @Mock
    private MonitorNotificationMetricsService monitorNotificationMetricsService;

    private ObjectMapper objectMapper;
    private ConsumerService consumerService;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        objectMapper.findAndRegisterModules();
        consumerService = new ConsumerService(processExecutionService, automaticProcessExecutionService, objectMapper, "default", monitorNotificationMetricsService);
    }

    @Test
    void consumeCaseImportedMessageWhenCaseOriginMatches() {
        UUID caseUuid = UUID.randomUUID();
        String caseName = "case1";
        String caseOrigin = "default";

        Message<UUID> message = MessageBuilder.withPayload(caseUuid)
                .setHeader("caseName", caseName)
                .setHeader("caseOrigin", caseOrigin)
                .build();

        consumerService.consumeCaseImported().accept(message);

        verify(automaticProcessExecutionService).executeAutomaticProcesses(caseUuid, caseName);
    }

    @Test
    void consumeCaseImportedMessageWhenCaseOriginDoesNotMatch() {
        UUID caseUuid = UUID.randomUUID();
        String caseName = "case1";
        String caseOrigin = "other-origin";

        Message<UUID> message = MessageBuilder.withPayload(caseUuid)
                .setHeader("caseName", caseName)
                .setHeader("caseOrigin", caseOrigin)
                .build();

        consumerService.consumeCaseImported().accept(message);

        verify(automaticProcessExecutionService, never()).executeAutomaticProcesses(caseUuid, caseName);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"Connection refused", "", "  "})
    void consumeRunDeadLetterMessages(String exceptionMessage) {
        UUID securityAnalysisExecutionId = UUID.randomUUID();
        ProcessRunMessage<SecurityAnalysisConfig> securityAnalysisMessage = new ProcessRunMessage<>(
            securityAnalysisExecutionId,
            UUID.randomUUID(),
            new SecurityAnalysisConfig(UUID.randomUUID(), List.of(), UUID.randomUUID()),
            UUID.randomUUID(),
            null
        );
        UUID loadFlowExecutionId = UUID.randomUUID();
        ProcessRunMessage<LoadFlowConfig> loadFlowMessage = new ProcessRunMessage<>(
            loadFlowExecutionId,
            UUID.randomUUID(),
            new LoadFlowConfig(UUID.randomUUID(), List.of()),
            UUID.randomUUID(),
            null
        );
        UUID shortCircuitExecutionId = UUID.randomUUID();
        ProcessRunMessage<ShortCircuitConfig> shortCircuitMessage = new ProcessRunMessage<>(
            shortCircuitExecutionId,
            UUID.randomUUID(),
            new ShortCircuitConfig(UUID.randomUUID(), List.of()),
            UUID.randomUUID(),
            null
        );

        Map<String, Object> headers = exceptionMessage == null ? Map.of() : Map.of("x-exception-message", exceptionMessage);
        consumerService.consumeSecurityAnalysisRunDlq().accept(new GenericMessage<>(securityAnalysisMessage, headers));
        consumerService.consumeLoadFlowRunDlq().accept(new GenericMessage<>(loadFlowMessage, headers));
        consumerService.consumeShortCircuitRunDlq().accept(new GenericMessage<>(shortCircuitMessage, headers));

        String expectedFailureMessage = exceptionMessage == null || exceptionMessage.isBlank()
            ? "Process execution was dead-lettered. No exception details were provided."
            : "Process execution was dead-lettered. Exception details: " + exceptionMessage;
        verify(processExecutionService).failExecutionFromDeadLetter(securityAnalysisExecutionId, ProcessType.SECURITY_ANALYSIS, expectedFailureMessage);
        verify(processExecutionService).failExecutionFromDeadLetter(loadFlowExecutionId, ProcessType.LOADFLOW, expectedFailureMessage);
        verify(processExecutionService).failExecutionFromDeadLetter(shortCircuitExecutionId, ProcessType.SHORT_CIRCUIT, expectedFailureMessage);
    }

    @Test
    void consumeProcessExecutionStatusUpdateMessage() throws JsonProcessingException {
        UUID executionId = UUID.randomUUID();
        Instant startedAt = Instant.parse("2025-01-01T11:59:00Z");
        Instant completedAt = Instant.parse("2025-01-01T12:00:00Z");

        ProcessExecutionStatusUpdate statusUpdate = ProcessExecutionStatusUpdate.builder()
                .status(ProcessStatus.RUNNING)
                .executionEnvName("env-1")
                .startedAt(startedAt)
                .completedAt(completedAt)
                .build();

        String payload = objectMapper.writeValueAsString(statusUpdate);
        assertThat(objectMapper.readTree(payload).has(ConsumerService.HEADER_PROCESS_TYPE)).isFalse();
        Message<String> message = MessageBuilder.withPayload(payload)
            .setHeader(ConsumerService.HEADER_MESSAGE_TYPE, MessageType.EXECUTION_STATUS_UPDATE.toString())
            .setHeader(ConsumerService.HEADER_EXECUTION_ID, executionId.toString())
            .setHeader(ConsumerService.HEADER_PROCESS_TYPE, ProcessType.SECURITY_ANALYSIS.name())
            .build();
        Consumer<Message<String>> consumer = consumerService.consumeMonitorWorkerUpdate();

        consumer.accept(message);

        verify(processExecutionService).updateExecutionStatus(executionId, ProcessType.SECURITY_ANALYSIS, statusUpdate);
        verify(processExecutionService, never()).updateStepStatus(any(), any(), any());
    }

    @Test
    void consumeMonitorWorkerUpdateThrowsOnInvalidJson() {
        UUID executionId = UUID.randomUUID();
        String invalidPayload = "{invalid json}";
        Map<String, Object> headers = new HashMap<>();
        headers.put(ConsumerService.HEADER_MESSAGE_TYPE, MessageType.EXECUTION_STATUS_UPDATE.toString());
        headers.put(ConsumerService.HEADER_EXECUTION_ID, executionId.toString());
        headers.put(ConsumerService.HEADER_PROCESS_TYPE, ProcessType.SECURITY_ANALYSIS.name());
        Message<String> message = new GenericMessage<>(invalidPayload, headers);
        Consumer<Message<String>> consumer = consumerService.consumeMonitorWorkerUpdate();

        assertThatThrownBy(() -> consumer.accept(message))
                .isInstanceOf(UncheckedIOException.class)
                .hasMessageContaining("Failed to parse payload as ProcessExecutionStatusUpdate");

        verify(processExecutionService, never()).updateExecutionStatus(any(), any(), any());
        verify(processExecutionService, never()).updateStepStatus(any(), any(), any());
    }

    @Test
    void consumeMonitorWorkerUpdateStepsStatusesThrowsOnInvalidJson() {
        UUID executionId = UUID.randomUUID();
        String invalidPayload = "{invalid json}";
        Map<String, Object> headers = new HashMap<>();
        headers.put(ConsumerService.HEADER_MESSAGE_TYPE, MessageType.STEPS_STATUSES_UPDATE.toString());
        headers.put(ConsumerService.HEADER_EXECUTION_ID, executionId.toString());
        headers.put(ConsumerService.HEADER_PROCESS_TYPE, ProcessType.SECURITY_ANALYSIS.name());
        Message<String> message = new GenericMessage<>(invalidPayload, headers);
        Consumer<Message<String>> consumer = consumerService.consumeMonitorWorkerUpdate();

        assertThatThrownBy(() -> consumer.accept(message))
            .isInstanceOf(UncheckedIOException.class)
            .hasMessageContaining("Failed to parse payload as " + new TypeReference<List<ProcessExecutionStep>>() { }.getType().getTypeName());

        verify(processExecutionService, never()).updateExecutionStatus(any(), any(), any());
        verify(processExecutionService, never()).updateStepsStatuses(any(), any(), any());
    }

    @Test
    void consumeProcessExecutionStepUpdateMessage() throws JsonProcessingException {
        UUID executionId = UUID.randomUUID();
        UUID stepId = UUID.randomUUID();
        ProcessExecutionStep stepUpdate = ProcessExecutionStep.builder()
                .id(stepId)
                .stepType("LOAD_FLOW")
                .status(StepStatus.RUNNING)
                .startedAt(Instant.now())
                .build();
        String payload = objectMapper.writeValueAsString(stepUpdate);
        Map<String, Object> headers = new HashMap<>();
        headers.put(ConsumerService.HEADER_MESSAGE_TYPE, MessageType.STEP_STATUS_UPDATE.toString());
        headers.put(ConsumerService.HEADER_EXECUTION_ID, executionId.toString());
        headers.put(ConsumerService.HEADER_PROCESS_TYPE, ProcessType.LOADFLOW.name());
        Message<String> message = new GenericMessage<>(payload, headers);
        Consumer<Message<String>> consumer = consumerService.consumeMonitorWorkerUpdate();

        consumer.accept(message);

        verify(processExecutionService).updateStepStatus(executionId, ProcessType.LOADFLOW, stepUpdate);
        verify(processExecutionService, never()).updateExecutionStatus(any(), any(), any());
    }

    @Test
    void consumeProcessExecutionStepsUpdateMessage() throws JsonProcessingException {
        UUID executionId = UUID.randomUUID();
        UUID stepId1 = UUID.randomUUID();
        UUID stepId2 = UUID.randomUUID();
        ProcessExecutionStep stepUpdate1 = ProcessExecutionStep.builder()
            .id(stepId1)
            .stepType("LOAD_NETWORK")
            .status(StepStatus.SCHEDULED)
            .startedAt(Instant.now())
            .build();
        ProcessExecutionStep stepUpdate2 = ProcessExecutionStep.builder()
            .id(stepId2)
            .stepType("SECURITY_ANALYSIS")
            .status(StepStatus.SCHEDULED)
            .startedAt(Instant.now())
            .build();
        String payload = objectMapper.writeValueAsString(List.of(stepUpdate1, stepUpdate2));
        Map<String, Object> headers = new HashMap<>();
        headers.put(ConsumerService.HEADER_MESSAGE_TYPE, MessageType.STEPS_STATUSES_UPDATE.toString());
        headers.put(ConsumerService.HEADER_EXECUTION_ID, executionId.toString());
        headers.put(ConsumerService.HEADER_PROCESS_TYPE, ProcessType.SECURITY_ANALYSIS.name());
        Message<String> message = new GenericMessage<>(payload, headers);
        Consumer<Message<String>> consumer = consumerService.consumeMonitorWorkerUpdate();

        consumer.accept(message);

        verify(processExecutionService).updateStepsStatuses(executionId, ProcessType.SECURITY_ANALYSIS, List.of(stepUpdate1, stepUpdate2));
        verify(processExecutionService, never()).updateStepStatus(any(), any(), any());
        verify(processExecutionService, never()).updateExecutionStatus(any(), any(), any());
    }
}
