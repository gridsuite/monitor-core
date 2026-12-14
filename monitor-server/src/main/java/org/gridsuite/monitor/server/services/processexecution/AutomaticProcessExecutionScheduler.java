/**
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.gridsuite.monitor.server.services.processexecution;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.cloud.stream.function.StreamBridge;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * @author Radouane Khouadri <redouane.khouadri_externe at rte-france.com>
 */
@Component
@ConditionalOnProperty(prefix = "monitor.automatic-execution", name = "case-uuid")
//FIXME: Delete this class when automatic execution is fully implemented in the backend and use real notifications
public class AutomaticProcessExecutionScheduler {
    private static final String PUBLISH_AUTOMATIC_EXECUTION_OUT_0 = "publishAutomaticExecution-out-0";

    private final StreamBridge publisher;
    private final UUID caseUuid;

    public AutomaticProcessExecutionScheduler(
        StreamBridge publisher,
        @Value("${monitor.automatic-execution.case-uuid}") UUID caseUuid
    ) {
        this.publisher = publisher;
        this.caseUuid = caseUuid;
    }

    @Scheduled(fixedRateString = "${monitor.automatic-execution.interval:PT30M}")
    public void publishAutomaticExecution() {
        publisher.send(PUBLISH_AUTOMATIC_EXECUTION_OUT_0, caseUuid.toString());
    }
}
