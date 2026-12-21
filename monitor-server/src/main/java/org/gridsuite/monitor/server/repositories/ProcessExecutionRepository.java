/**
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.gridsuite.monitor.server.repositories;

import org.gridsuite.monitor.server.entities.processexecution.ProcessExecutionEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.NativeQuery;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * @author Antoine Bouhours <antoine.bouhours at rte-france.com>
 */
@Repository
public interface ProcessExecutionRepository extends JpaRepository<ProcessExecutionEntity, UUID> {
    List<ProcessExecutionEntity> findAllByScheduledAtIsNotNullOrderByScheduledAtDesc();

    List<ProcessExecutionEntity> findAllByScheduledAtBeforeAndRetainedFalse(Instant date);

    @NativeQuery("""
        WITH tab_completed AS (
            SELECT *, row_number() over (PARTITION BY type ORDER BY scheduled_at DESC) AS row_num
            FROM process_execution
            WHERE
                user_id='Automatic'
                AND status='COMPLETED'
        ),
        tab_failed AS (
            SELECT *, row_number() over (PARTITION BY type ORDER BY scheduled_at DESC) AS row_num
            FROM process_execution
            WHERE
                user_id='Automatic'
                AND status='FAILED'
                AND scheduled_at > (SELECT MIN(scheduled_at)
                                    FROM tab_completed)
        ),
        result AS (
            SELECT *
            FROM tab_completed WHERE row_num <= 3
            UNION ALL
            SELECT *
            FROM tab_failed WHERE row_num = 1
        )
        SELECT *
        FROM result
        ORDER BY type, scheduled_at DESC
        """)
    List<ProcessExecutionEntity> findLastThreeCompletedAndLastRecentlyFailedAutomatic();
}
