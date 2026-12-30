/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.gridsuite.monitor.worker.server.core.exceptions;

/**
 * @author Radouane Khouadri <radouane.khouadri_externe at rte-france.com>
 */
public enum ProcessStepBusinessErrorCode {
    SECURITY_ANALYSIS_CONTINGENCY_LIST_CONFIG_EMPTY("securityAnalysis.contingencyListConfigEmpty"),
    SHORT_CIRCUIT_MISSING_EXTENSION_DATA("shortcircuit.missingExtensionData"),
    SHORT_CIRCUIT_INCONSISTENT_VOLTAGE_LEVELS("shortcircuit.inconsistentVoltageLevels");

    private final String value;

    ProcessStepBusinessErrorCode(String value) {
        this.value = value;
    }

    public String value() {
        return value;
    }
}
