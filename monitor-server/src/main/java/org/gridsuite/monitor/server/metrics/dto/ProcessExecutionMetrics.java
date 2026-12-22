package org.gridsuite.monitor.server.metrics.dto;

import java.time.Duration;
import java.time.Instant;

public record ProcessExecutionMetrics(Instant completedAt, Duration duration, boolean isResultAvailable) {
}
