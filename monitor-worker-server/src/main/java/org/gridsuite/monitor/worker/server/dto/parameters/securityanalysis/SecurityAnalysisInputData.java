/**
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.gridsuite.monitor.worker.server.dto.parameters.securityanalysis;

import com.powsybl.security.SecurityAnalysisParameters;
import com.powsybl.security.limitreduction.LimitReduction;
import org.gridsuite.actions.dto.evaluation.ContingencyInfos;

import java.util.List;

/**
 * @author Franck Lecuyer <franck.lecuyer at rte-france.com>
 */
public record SecurityAnalysisInputData(
    SecurityAnalysisParameters securityAnalysisParameters,
    List<ContingencyInfos> contingencyInfos,
    String provider,
    List<LimitReduction> limitReductions
) {
}
