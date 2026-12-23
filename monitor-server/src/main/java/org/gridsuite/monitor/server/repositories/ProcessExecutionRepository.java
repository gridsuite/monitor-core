/**
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.gridsuite.monitor.server.repositories;

import org.gridsuite.monitor.commons.types.processexecution.ProcessExecutionTriggerType;
import org.gridsuite.monitor.commons.types.processexecution.ProcessStatus;
import org.gridsuite.monitor.commons.types.processexecution.ProcessType;
import org.gridsuite.monitor.server.entities.processexecution.ProcessExecutionEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * @author Antoine Bouhours <antoine.bouhours at rte-france.com>
 */
@Repository
public interface ProcessExecutionRepository extends JpaRepository<ProcessExecutionEntity, UUID> {
    List<ProcessExecutionEntity> findAllByScheduledAtIsNotNullOrderByScheduledAtDesc();

    List<ProcessExecutionEntity> findAllByScheduledAtBeforeAndRetainedFalse(Instant date);

    List<ProcessExecutionEntity> findTop3ByTypeAndTriggerTypeAndStatusOrderByScheduledAtDesc(ProcessType type, ProcessExecutionTriggerType triggerType, ProcessStatus status);

    Optional<ProcessExecutionEntity> findFirstByTypeAndTriggerTypeAndStatusOrderByScheduledAtDesc(ProcessType type, ProcessExecutionTriggerType triggerType, ProcessStatus status);
}
