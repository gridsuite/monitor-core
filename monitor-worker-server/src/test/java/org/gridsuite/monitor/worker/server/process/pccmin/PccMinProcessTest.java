/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.gridsuite.monitor.worker.server.process.pccmin;

import org.gridsuite.monitor.commons.types.processconfig.PccMinConfig;
import org.gridsuite.monitor.commons.types.processexecution.ProcessType;
import org.gridsuite.monitor.worker.server.core.process.AbstractProcessTest;
import org.gridsuite.monitor.worker.server.core.process.ProcessStep;
import org.gridsuite.monitor.worker.server.process.commons.steps.ApplyModificationsStep;
import org.gridsuite.monitor.worker.server.process.commons.steps.LoadNetworkStep;
import org.gridsuite.monitor.worker.server.process.pccmin.steps.PccMinRunComputationStep;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

/**
 * @author Khouloud Kessemtini <khouloud.kessemtini at rte-france.com>
 */
@ExtendWith(MockitoExtension.class)
class PccMinProcessTest extends AbstractProcessTest<PccMinConfig, PccMinProcess> {

    @Mock
    private LoadNetworkStep<PccMinConfig> loadNetworkStep;

    @Mock
    private ApplyModificationsStep<PccMinConfig> applyModificationsStep;

    @Mock
    private PccMinRunComputationStep runComputationStep;

    @BeforeEach
    protected void setUp() {
        process = new PccMinProcess(
            loadNetworkStep,
            applyModificationsStep,
            runComputationStep
        );
    }

    @Override
    protected List<ProcessStep<PccMinConfig>> getExpectedSteps() {
        return List.of(
            loadNetworkStep,
            applyModificationsStep,
            runComputationStep
        );
    }

    @Override
    protected ProcessType getExpectedProcessType() {
        return ProcessType.PCC_MIN;
    }
}
