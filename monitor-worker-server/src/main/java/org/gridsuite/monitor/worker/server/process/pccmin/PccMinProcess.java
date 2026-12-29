/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.gridsuite.monitor.worker.server.process.pccmin;

import org.gridsuite.monitor.commons.types.processconfig.PccMinConfig;
import org.gridsuite.monitor.commons.types.processexecution.ProcessType;
import org.gridsuite.monitor.worker.server.core.process.AbstractProcess;
import org.gridsuite.monitor.worker.server.core.process.ProcessStep;
import org.gridsuite.monitor.worker.server.process.commons.steps.ApplyModificationsStep;
import org.gridsuite.monitor.worker.server.process.commons.steps.LoadNetworkStep;
import org.gridsuite.monitor.worker.server.process.pccmin.steps.PccMinRunComputationStep;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * @author Khouloud Kessemtini <khouloud.kessemtini at rte-france.com>
 */
@Component
public class PccMinProcess extends AbstractProcess<PccMinConfig> {

    private final LoadNetworkStep<PccMinConfig> loadNetworkStep;
    private final ApplyModificationsStep<PccMinConfig> applyModificationsStep;
    private final PccMinRunComputationStep runComputationStep;

    public PccMinProcess(
        LoadNetworkStep<PccMinConfig> loadNetworkStep,
        ApplyModificationsStep<PccMinConfig> applyModificationsStep,
        PccMinRunComputationStep runComputationStep) {
        super(ProcessType.PCC_MIN);
        this.loadNetworkStep = loadNetworkStep;
        this.applyModificationsStep = applyModificationsStep;
        this.runComputationStep = runComputationStep;
    }

    @Override
    protected List<ProcessStep<PccMinConfig>> defineSteps() {
        return List.of(
            loadNetworkStep,
            applyModificationsStep,
            runComputationStep
        );
    }
}
