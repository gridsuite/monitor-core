/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.gridsuite.monitor.worker.server.process.loadflow.steps;

import com.powsybl.commons.report.ReportNode;
import com.powsybl.loadflow.LoadFlow;
import com.powsybl.loadflow.LoadFlowResult;
import com.powsybl.loadflow.LoadFlowRunParameters;
import org.gridsuite.computation.loadflow.LoadFlowPostprocessor;
import org.gridsuite.computation.loadflow.LoadFlowPreprocessor;
import org.gridsuite.monitor.commons.types.processconfig.LoadFlowConfig;
import org.gridsuite.monitor.commons.types.result.ResultInfos;
import org.gridsuite.monitor.commons.types.result.ResultType;
import org.gridsuite.monitor.worker.server.clients.LoadFlowRestClient;
import org.gridsuite.monitor.worker.server.core.context.ProcessStepExecutionContext;
import org.gridsuite.monitor.worker.server.core.process.AbstractProcessStep;
import org.gridsuite.monitor.worker.server.orchestrator.TaskManager;
import org.gridsuite.monitor.worker.server.process.loadflow.LoadflowStepType;
import org.springframework.stereotype.Component;

import java.util.Objects;
import java.util.UUID;

/**
 * @author Caroline Jeandat {@literal <caroline.jeandat at rte-france.com>}
 */
@Component
public class LoadflowRunComputationStep extends AbstractProcessStep<LoadFlowConfig> {

    private final LoadFlowRestClient loadflowRestClient;
    private final TaskManager taskManager;

    protected LoadflowRunComputationStep(LoadFlowRestClient loadflowRestClient, TaskManager taskManager) {
        super(LoadflowStepType.RUN_LF_COMPUTATION);
        this.loadflowRestClient = loadflowRestClient;
        this.taskManager = taskManager;
    }

    @Override
    public void execute(ProcessStepExecutionContext<LoadFlowConfig> context) {
        Objects.requireNonNull(context.getNetwork());

        ReportNode reportNode = context.getReportNode();

        var parameters = loadflowRestClient.getPreparedParameters(context.getConfig().loadflowParametersUuid());
        LoadFlowPreprocessor.prepareRunParameters(parameters.parameters(), false);
        LoadFlowRunParameters runParameters = new LoadFlowRunParameters()
            .setParameters(parameters.parameters())
            .setReportNode(reportNode);
        LoadFlowResult result = taskManager.runComputation(context.getProcessExecutionId(),
                () -> LoadFlow.find(parameters.provider()).runAsync(context.getNetwork(), runParameters));

        var enriched = LoadFlowPostprocessor.process(result, context.getNetwork(), parameters.parameters(),
                parameters.limitReduction(), parameters.limitReductions());
        UUID resultUuid = loadflowRestClient.saveEnrichedResult(enriched);
        ResultInfos resultInfos = new ResultInfos(resultUuid, ResultType.LOADFLOW);
        context.setResultInfos(resultInfos);
    }
}
