/**
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.gridsuite.monitor.server.mappers.processexecution;

import org.gridsuite.monitor.commons.types.processexecution.ProcessExecutionTriggerType;
import org.gridsuite.monitor.commons.types.processexecution.ProcessStatus;
import org.gridsuite.monitor.commons.types.processexecution.ProcessType;
import org.gridsuite.monitor.server.entities.processexecution.ProcessExecutionEntity;
import org.junit.jupiter.api.Test;
import org.mapstruct.factory.Mappers;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * @author Radouane KHOUADRI {@literal <redouane.khouadri_externe at rte-france.com>}
 */
class ProcessExecutionMapperTest {

    private final ProcessExecutionMapper mapper = Mappers.getMapper(ProcessExecutionMapper.class);

    private ProcessExecutionEntity createEntity(String debugFileLocation) {
        return ProcessExecutionEntity.builder()
                .id(UUID.randomUUID())
                .type(ProcessType.SECURITY_ANALYSIS)
                .caseUuid(UUID.randomUUID())
                .caseName("case")
                .processConfigId(UUID.randomUUID())
                .status(ProcessStatus.RUNNING)
                .triggerType(ProcessExecutionTriggerType.MANUAL)
                .executionEnvName("env")
                .userId("user")
                .debugFileLocation(debugFileLocation)
                .build();
    }

    @Test
    void testIsDebugTrue() {
        assertTrue(mapper.toDto(createEntity("/path/to/debug")).isDebug());
    }

    @Test
    void testIsDebugFalse() {
        assertFalse(mapper.toDto(createEntity(null)).isDebug());
    }
}
