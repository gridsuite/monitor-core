/**
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.gridsuite.monitor.server.dto.processexecution;

import org.gridsuite.monitor.commons.types.messaging.ProcessExecutionStatusUpdate;
import org.gridsuite.monitor.commons.types.processexecution.ProcessStatus;

public sealed interface ProcessExecutionUpdate {
    default boolean marksCanceled() {
        return false;
    }

    record Retention(boolean retained) implements ProcessExecutionUpdate {
    }

    record Status(ProcessExecutionStatusUpdate payload) implements ProcessExecutionUpdate {
        @Override
        public boolean marksCanceled() {
            return payload.getStatus() == ProcessStatus.CANCELED;
        }
    }

    record DeadLetterFailure(String failureMessage) implements ProcessExecutionUpdate {
    }
}
