/**
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.gridsuite.monitor.server.services.processexecution;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class ProcessExecutionPurgeSchedulerTest {

    @Mock
    private ProcessExecutionService processExecutionService;

    @Test
    void purgeShouldDelegateWithRetentionDate() {
        long retentionDays = 10;
        ProcessExecutionPurgeScheduler scheduler = new ProcessExecutionPurgeScheduler(processExecutionService, retentionDays);
        Instant before = Instant.now();

        scheduler.purgeExpiredProcessExecutions();

        ArgumentCaptor<Instant> captor = ArgumentCaptor.forClass(Instant.class);
        verify(processExecutionService).purgeExpiredExecutions(captor.capture());
        // verify date passed as parameter is between T1 - 10D and T2 - 10D
        // T1 : Instant before executing code
        // T2 : Instant after purge is done
        assertThat(captor.getValue()).isBetween(before.minus(Duration.ofDays(retentionDays)), Instant.now().minus(Duration.ofDays(retentionDays)));
    }
}
