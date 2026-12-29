/**
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.gridsuite.monitor.server.services.metrics;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.concurrent.atomic.AtomicLong;

@Service
public class MonitorNotificationMetricsService {

    private final AtomicLong lastNotificationTimestamp = new AtomicLong();

    public MonitorNotificationMetricsService(MeterRegistry registry) {
        Gauge.builder("monitor.notification.network.last", lastNotificationTimestamp, AtomicLong::get)
            .description("Timestamp of the last network received notification")
            .baseUnit("seconds")
            .register(registry);
    }

    public void recordNetworkReceivedNotification() {
        lastNotificationTimestamp.set(Instant.now().getEpochSecond());
    }
}
