/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.gridsuite.monitor.worker.server.core.exceptions;

import com.powsybl.commons.PowsyblException;

import java.util.Objects;

/**
 * @author Radouane Khouadri <radouane.khouadri_externe at rte-france.com>
 */
public class ProcessStepBusinessException extends PowsyblException {
    private final ProcessStepBusinessErrorCode businessErrorCode;

    public ProcessStepBusinessException(ProcessStepBusinessErrorCode businessErrorCode, String message) {
        super(message);
        this.businessErrorCode = Objects.requireNonNull(businessErrorCode);
    }

    public ProcessStepBusinessErrorCode getBusinessErrorCode() {
        return businessErrorCode;
    }
}
