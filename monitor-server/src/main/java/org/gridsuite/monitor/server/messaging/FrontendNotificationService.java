/**
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.gridsuite.monitor.server.messaging;

import lombok.RequiredArgsConstructor;
import org.gridsuite.monitor.commons.types.processexecution.ProcessType;
import org.gridsuite.monitor.commons.types.processexecution.UpdateProcessType;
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
public class FrontendNotificationService {

    public static final String PROCESS_EXECUTION_ID = "processExecutionId";
    public static final String PROCESS_TYPE = "processType";
    public static final String PUBLISH_MONITOR_UPDATE_OUT_0 = "publishMonitorUpdate-out-0";
    public static final String UPDATE_TYPE = "updateType";
    private final StreamBridge publisher;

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
