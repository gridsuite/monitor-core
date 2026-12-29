/**
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.gridsuite.monitor.commons.types.processexecution;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import lombok.Builder;

import java.time.Instant;
import java.util.UUID;

/**
 * @author Franck Lecuyer <franck.lecuyer at rte-france.com>
 */
@Schema(description = "Process execution data")
@Builder
public record ProcessExecution(
    @NotNull
    UUID id,
    @NotNull
    ProcessType type,
    @NotNull
    UUID caseUuid,
    @NotNull
    String caseName,
    @NotNull
    UUID processConfigId,
    @NotNull
    ProcessStatus status,
    @NotNull
    ProcessExecutionTriggerType triggerType,
    @NotNull
    String executionEnvName,
    Instant scheduledAt,
    Instant startedAt,
    Instant completedAt,
    UUID reportId,
    @NotNull
    String userId,
    String userIdentity,
    boolean isDebug,
    boolean retained
) {
    public ProcessExecution withUserIdentity(String userIdentity) {
        return new ProcessExecution(
                id,
                type,
                caseUuid,
                caseName,
                processConfigId,
                status,
                triggerType,
                executionEnvName,
                scheduledAt,
                startedAt,
                completedAt,
                reportId,
                userId,
                userIdentity,
                isDebug,
                retained
        );
    }
}
