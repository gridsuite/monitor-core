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
            WITH completed_ranked AS (
                SELECT
                    *,
                    ROW_NUMBER() OVER (
                        PARTITION BY type
                        ORDER BY scheduled_at DESC
                    ) AS row_num
                FROM process_execution
                WHERE trigger_type = 'AUTO'
                  AND status = 'COMPLETED'
            ),
            completed_selected AS (
                SELECT *
                FROM completed_ranked
                WHERE row_num <= 3
            ),
            completed_threshold AS (
                SELECT
                    type,
                    MIN(scheduled_at) AS oldest_scheduled_at
                FROM completed_selected
                GROUP BY type
            ),
            failed_ranked AS (
                SELECT
                    *,
                    ROW_NUMBER() OVER (
                        PARTITION BY type
                        ORDER BY scheduled_at DESC
                    ) AS row_num
                FROM process_execution
                WHERE trigger_type = 'AUTO'
                  AND status = 'FAILED'
            ),
            failed_selected AS (
                SELECT failed_ranked.*
                FROM failed_ranked
                LEFT JOIN completed_threshold
                    ON completed_threshold.type = failed_ranked.type
                WHERE failed_ranked.row_num = 1
                  AND (completed_threshold.oldest_scheduled_at IS NULL
                       OR failed_ranked.scheduled_at > completed_threshold.oldest_scheduled_at)
            ),
            result AS (
                SELECT *
                FROM completed_selected

                UNION ALL

                SELECT *
                FROM failed_selected
            )
            SELECT *
            FROM result
            ORDER BY type, scheduled_at DESC
        """)
    List<ProcessExecutionEntity> findLastThreeCompletedAndLastRecentlyFailedAutomatic();
}
