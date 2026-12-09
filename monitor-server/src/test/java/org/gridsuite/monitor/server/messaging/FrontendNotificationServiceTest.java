/**
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.gridsuite.monitor.server.messaging;

import org.gridsuite.monitor.commons.types.processexecution.ProcessType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.cloud.stream.function.StreamBridge;
import org.springframework.messaging.Message;

import java.util.UUID;

import static org.gridsuite.monitor.commons.types.processexecution.UpdateProcessType.PROCESS_EXECUTION_UPDATED;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;

/**
 * @author Antoine Bouhours <antoine.bouhours at rte-france.com>
 */
@ExtendWith(MockitoExtension.class)
class FrontendNotificationServiceTest {

    @Mock
    private StreamBridge publisher;

    @InjectMocks
    private FrontendNotificationService frontendNotificationService;

    @Test
    void sendProcessUpdatedMessage() {
        UUID executionId = UUID.randomUUID();
        frontendNotificationService.sendProcessUpdatedMessage(PROCESS_EXECUTION_UPDATED, executionId, ProcessType.SECURITY_ANALYSIS);

        verify(publisher).send(
            eq("publishMonitorUpdate-out-0"),
            argThat((Message<?> message) ->
                message.getPayload().equals("") &&
                    PROCESS_EXECUTION_UPDATED.name().equals(message.getHeaders().get("updateType")) &&
                    executionId.equals(message.getHeaders().get("processExecutionId")) &&
                    ProcessType.SECURITY_ANALYSIS.name().equals(message.getHeaders().get("processType")))
        );
    }

    @Test
    void sendAutomaticProcessConfigUpdateMessage() {
        frontendNotificationService.sendAutomaticProcessConfigUpdateMessage();

        verify(publisher).send(
            eq("publishMonitorUpdate-out-0"),
            argThat((Message<?> message) ->
                message.getPayload().equals("") &&
                    "AUTOMATIC_PROCESS_CONFIG_UPDATED".equals(message.getHeaders().get("updateType")))
        );
    }
}
