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
import org.gridsuite.monitor.commons.types.processexecution.ProcessType;
import org.gridsuite.monitor.server.services.metrics.MonitorNotificationMetricsService;
import org.gridsuite.monitor.server.services.processexecution.AutomaticProcessExecutionService;
import org.gridsuite.monitor.server.services.processexecution.ProcessExecutionService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.Message;

import java.io.UncheckedIOException;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * @author Antoine Bouhours <antoine.bouhours at rte-france.com>
 */
@Configuration
public class ConsumerService {

    private static final Logger LOGGER = LoggerFactory.getLogger(ConsumerService.class);

    public static final String HEADER_MESSAGE_TYPE = "messageType";
    public static final String HEADER_EXECUTION_ID = "executionId";
    public static final String HEADER_PROCESS_TYPE = "processType";
    public static final String HEADER_EXCEPTION_MESSAGE = "x-exception-message";
    private static final String DEAD_LETTER_FAILURE_MESSAGE = "Process execution was dead-lettered. No exception details were provided.";
    private static final String DEAD_LETTER_FAILURE_MESSAGE_WITH_EXCEPTION = "Process execution was dead-lettered. Exception details: ";

    private final ProcessExecutionService processExecutionService;
    private final AutomaticProcessExecutionService automaticProcessExecutionService;
    private final ObjectMapper objectMapper;
    private final String configuredCaseOrigin;
    private final MonitorNotificationMetricsService monitorNotificationMetricsService;

    @Autowired
    public ConsumerService(
        ProcessExecutionService processExecutionService,
        AutomaticProcessExecutionService automaticProcessExecutionService,
        ObjectMapper objectMapper,
        @Value("${monitor.automatic-execution.case-origin:}") String configuredCaseOrigin,
        MonitorNotificationMetricsService monitorNotificationMetricsService) {
        this.processExecutionService = processExecutionService;
        this.automaticProcessExecutionService = automaticProcessExecutionService;
        this.objectMapper = objectMapper;
        this.configuredCaseOrigin = configuredCaseOrigin;
        this.monitorNotificationMetricsService = monitorNotificationMetricsService;
    }

    @Bean
    public Consumer<Message<UUID>> consumeCaseImported() {
        return message -> {
            UUID caseUuid = message.getPayload();
            String caseName = message.getHeaders().get("caseName", String.class);
            String caseOrigin = message.getHeaders().get("caseOrigin", String.class);

            LOGGER.debug("Received case imported: uuid={}, origin={}", caseUuid, caseOrigin);

            if (configuredCaseOrigin != null && configuredCaseOrigin.equals(caseOrigin)) {
                LOGGER.info("Case origin matches configuration ({}), executing automatic processes for case {}", configuredCaseOrigin, caseUuid);
                monitorNotificationMetricsService.recordNetworkReceivedNotification();
                automaticProcessExecutionService.executeAutomaticProcesses(caseUuid, caseName);
            } else {
                LOGGER.debug("Case origin '{}' does not match configured origin '{}', skipping automatic execution", caseOrigin, configuredCaseOrigin);
            }
        };
    }

    @Bean
    public Consumer<Message<String>> consumeMonitorWorkerUpdate() {
        return message -> {
            String messageTypeStr = message.getHeaders().get(HEADER_MESSAGE_TYPE, String.class);
            MessageType messageType = MessageType.valueOf(messageTypeStr);
            String executionIdStr = message.getHeaders().get(HEADER_EXECUTION_ID, String.class);
            UUID executionId = UUID.fromString(executionIdStr);
            String processTypeStr = message.getHeaders().get(HEADER_PROCESS_TYPE, String.class);
            ProcessType processType = ProcessType.valueOf(processTypeStr);

            switch (messageType) {
                case EXECUTION_STATUS_UPDATE -> handleExecutionStatusUpdate(executionId, processType, message);
                case STEP_STATUS_UPDATE -> handleStepStatusUpdate(executionId, processType, message);
                case STEPS_STATUSES_UPDATE -> handleStepsStatusesUpdate(executionId, processType, message);
                default -> LOGGER.warn("Unknown message type: {}", messageType);
            }
        };
    }

    @Bean
    public Consumer<Message<ProcessRunMessage<?>>> consumeSecurityAnalysisRunDlq() {
        return this::handleRunDeadLetter;
    }

    @Bean
    public Consumer<Message<ProcessRunMessage<?>>> consumeLoadFlowRunDlq() {
        return this::handleRunDeadLetter;
    }

    @Bean
    public Consumer<Message<ProcessRunMessage<?>>> consumeShortCircuitRunDlq() {
        return this::handleRunDeadLetter;
    }

    @Bean
    public Consumer<Message<ProcessRunMessage<?>>> consumePccMinRunDlq() {
        return this::handleRunDeadLetter;
    }

    private void handleRunDeadLetter(Message<ProcessRunMessage<?>> message) {
        ProcessRunMessage<?> runMessage = message.getPayload();
        String exceptionMessage = message.getHeaders().get(HEADER_EXCEPTION_MESSAGE, String.class);
        LOGGER.error("Process execution {} reached the dead-letter queue", runMessage.executionId());
        String failureMessage = exceptionMessage == null || exceptionMessage.isBlank()
            ? DEAD_LETTER_FAILURE_MESSAGE
            : DEAD_LETTER_FAILURE_MESSAGE_WITH_EXCEPTION + exceptionMessage;
        processExecutionService.failExecutionFromDeadLetter(runMessage.executionId(), runMessage.processType(), failureMessage);
    }

    private void handleExecutionStatusUpdate(UUID executionId, ProcessType processType, Message<String> message) {
        ProcessExecutionStatusUpdate payload = parsePayload(message.getPayload(), ProcessExecutionStatusUpdate.class);
        processExecutionService.updateExecutionStatus(executionId, processType, payload);
    }

    private void handleStepStatusUpdate(UUID executionId, ProcessType processType, Message<String> message) {
        ProcessExecutionStep processExecutionStep = parsePayload(message.getPayload(), ProcessExecutionStep.class);
        processExecutionService.updateStepStatus(executionId, processType, processExecutionStep);
    }

    private void handleStepsStatusesUpdate(UUID executionId, ProcessType processType, Message<String> message) {
        List<ProcessExecutionStep> processExecutionSteps = parsePayload(message.getPayload(), new TypeReference<List<ProcessExecutionStep>>() { });
        processExecutionService.updateStepsStatuses(executionId, processType, processExecutionSteps);
    }

    private <T> T parsePayload(String payload, Class<T> clazz) {
        try {
            return objectMapper.readValue(payload, clazz);
        } catch (JsonProcessingException e) {
            throw new UncheckedIOException("Failed to parse payload as " + clazz.getSimpleName(), e);
        }
    }

    private <T> T parsePayload(String payload, TypeReference<T> typeReference) {
        try {
            return objectMapper.readValue(payload, typeReference);
        } catch (JsonProcessingException e) {
            throw new UncheckedIOException("Failed to parse payload as " + typeReference.getType().getTypeName(), e);
        }
    }
}
