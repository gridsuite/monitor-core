/**
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.gridsuite.monitor.server.messaging;

import lombok.RequiredArgsConstructor;
import org.gridsuite.monitor.commons.types.messaging.ProcessRunMessage;
import org.gridsuite.monitor.commons.types.processconfig.ProcessConfig;
import org.gridsuite.monitor.commons.types.processexecution.ProcessType;
import org.gridsuite.monitor.commons.types.processexecution.UpdateProcessType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cloud.stream.function.StreamBridge;
import org.springframework.messaging.Message;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.stereotype.Service;

import java.util.UUID;

/**
 * @author Antoine Bouhours <antoine.bouhours at rte-france.com>
 */
@Service
@RequiredArgsConstructor
public class NotificationService {

    private static final Logger LOGGER = LoggerFactory.getLogger(NotificationService.class);

    public static final String PROCESS_EXECUTION_ID = "processExecutionId";
    public static final String PROCESS_TYPE = "processType";
    public static final String PUBLISH_MONITOR_UPDATE_OUT_0 = "publishMonitorUpdate-out-0";
    public static final String PUBLISH_PROCESS_CANCEL_0 = "publishProcessCancel-out-0";
    public static final String PUBLISH_AUTOMATIC_EXECUTION_OUT_0 = "publishAutomaticExecution-out-0";
    public static final String UPDATE_TYPE = "updateType";
    private final StreamBridge publisher;

    public void sendProcessRunMessage(UUID caseUuid, ProcessConfig processConfig, UUID executionId, UUID reportId, String debugFileLocation) {
        String bindingName = switch (processConfig.processType()) {
            case SECURITY_ANALYSIS -> "publishRunSecurityAnalysis-out-0";
            case LOADFLOW -> "publishRunLoadFlow-out-0";
            case SHORT_CIRCUIT -> "publishRunShortCircuit-out-0";
            case PCC_MIN -> "publishRunPccMin-out-0";
        };
        ProcessRunMessage<?> message = new ProcessRunMessage<>(executionId, caseUuid, processConfig, reportId, debugFileLocation);
        publisher.send(bindingName, message);
    }

    public void sendProcessCancelMessage(UUID executionId) {
        publisher.send(PUBLISH_PROCESS_CANCEL_0, executionId);
    }

    public void sendAutomaticExecutionMessage(UUID caseUuid) {
        publisher.send(PUBLISH_AUTOMATIC_EXECUTION_OUT_0, caseUuid.toString());
    }

    public void sendProcessUpdatedMessage(UpdateProcessType updateProcessType, UUID executionId, ProcessType processType) {
        Message<?> message = MessageBuilder.withPayload("")
            .setHeader(UPDATE_TYPE, updateProcessType.name())
            .setHeader(PROCESS_EXECUTION_ID, executionId)
            .setHeader(PROCESS_TYPE, processType.name())
            .build();

        publisher.send(PUBLISH_MONITOR_UPDATE_OUT_0, message);
    }

    public void sendAutomaticProcessConfigUpdateMessage() {
        Message<?> message = MessageBuilder.withPayload("")
            .setHeader(UPDATE_TYPE, "AUTOMATIC_PROCESS_CONFIG_UPDATED")
            .build();
        publisher.send(PUBLISH_MONITOR_UPDATE_OUT_0, message);
    }
}
