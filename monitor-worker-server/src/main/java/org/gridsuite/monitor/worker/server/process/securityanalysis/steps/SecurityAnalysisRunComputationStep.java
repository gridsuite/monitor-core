/**
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.gridsuite.monitor.worker.server.process.securityanalysis.steps;

import com.powsybl.commons.report.ReportNode;
import com.powsybl.commons.report.TypedValue;
import com.powsybl.contingency.Contingency;
import com.powsybl.security.LimitViolationsResult;
import com.powsybl.security.SecurityAnalysis;
import com.powsybl.security.SecurityAnalysisReport;
import com.powsybl.security.SecurityAnalysisResult;
import com.powsybl.security.SecurityAnalysisRunParameters;
import org.gridsuite.actions.dto.evaluation.ContingencyInfos;
import org.gridsuite.computation.securityanalysis.SecurityAnalysisPostprocessor;
import org.gridsuite.computation.securityanalysis.SecurityAnalysisPreprocessor;
import org.gridsuite.monitor.commons.types.processconfig.SecurityAnalysisConfig;
import org.gridsuite.monitor.commons.types.result.ResultInfos;
import org.gridsuite.monitor.commons.types.result.ResultType;
import org.gridsuite.monitor.worker.server.clients.SecurityAnalysisRestClient;
import org.gridsuite.monitor.worker.server.core.context.ProcessStepExecutionContext;
import org.gridsuite.monitor.worker.server.core.process.AbstractProcessStep;
import org.gridsuite.monitor.worker.server.dto.parameters.securityanalysis.SecurityAnalysisInputData;
import org.gridsuite.monitor.worker.server.orchestrator.TaskManager;
import org.gridsuite.monitor.worker.server.process.securityanalysis.SecurityAnalysisStepType;
import org.gridsuite.monitor.worker.server.services.SecurityAnalysisParametersService;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static com.powsybl.loadflow.LoadFlowResult.ComponentResult.Status.NO_CALCULATION;

/**
 * @author Antoine Bouhours <antoine.bouhours at rte-france.com>
 */
@Component
public class SecurityAnalysisRunComputationStep extends AbstractProcessStep<SecurityAnalysisConfig> {

    private final SecurityAnalysisRestClient securityAnalysisRestClient;
    private final SecurityAnalysisParametersService securityAnalysisParametersService;
    private final TaskManager taskManager;

    public SecurityAnalysisRunComputationStep(SecurityAnalysisRestClient securityAnalysisRestClient,
                                              SecurityAnalysisParametersService securityAnalysisParametersService,
                                              TaskManager taskManager) {
        super(SecurityAnalysisStepType.RUN_SA_COMPUTATION);
        this.securityAnalysisRestClient = securityAnalysisRestClient;
        this.securityAnalysisParametersService = securityAnalysisParametersService;
        this.taskManager = taskManager;
    }

    @Override
    public void execute(ProcessStepExecutionContext<SecurityAnalysisConfig> context) {
        Objects.requireNonNull(context.getNetwork());

        ReportNode reportNode = context.getReportNode();

        SecurityAnalysisInputData inputData = securityAnalysisParametersService.buildSecurityAnalysisInputData(
                context.getConfig().securityAnalysisParametersUuid(), context.getConfig().loadflowParametersUuid(), context.getNetwork());

        List<Contingency> contingencies = SecurityAnalysisPreprocessor.filterContingencies(inputData.contingencyInfos().stream()
                .map(ContingencyInfos::getContingency).toList());
        SecurityAnalysisResult result;
        if (contingencies.isEmpty()) {
            taskManager.checkCancellation(context.getProcessExecutionId());
            logNoContingencies(reportNode);
            result = new SecurityAnalysisResult(new LimitViolationsResult(Collections.emptyList()), NO_CALCULATION, Collections.emptyList());
        } else {
            SecurityAnalysisRunParameters runParameters = SecurityAnalysisPreprocessor.prepareRunParameters(
                    inputData.securityAnalysisParameters(), inputData.limitReductions()).setReportNode(reportNode);
            SecurityAnalysisReport saReport = taskManager.runComputation(context.getProcessExecutionId(),
                    () -> SecurityAnalysis.find(inputData.provider()).runAsync(context.getNetwork(), contingencies, runParameters));
            result = saReport.getResult();
        }
        if (context.getProcessReportId() != null) {
            logContingencyEquipmentsNotConnected(reportNode, inputData.contingencyInfos());
            logContingencyEquipmentsNotFound(reportNode, inputData.contingencyInfos());
        }

        ResultInfos resultInfos = new ResultInfos(UUID.randomUUID(), ResultType.SECURITY_ANALYSIS);
        securityAnalysisRestClient.saveResult(resultInfos.resultUUID(), SecurityAnalysisPostprocessor.process(result, context.getNetwork()));
        context.setResultInfos(resultInfos);
    }

    private static void logContingencyEquipmentsNotFound(ReportNode reportNode, List<ContingencyInfos> contingencyInfos) {
        List<ContingencyInfos> withMissingEquipments = contingencyInfos.stream()
                .filter(info -> info.getNotFoundElements() != null && !info.getNotFoundElements().isEmpty()).toList();
        if (!withMissingEquipments.isEmpty()) {
            ReportNode elementsNotFoundReport = reportNode.newReportNode()
                    .withMessageTemplate("security.analysis.server.notFoundEquipments")
                    .add();
            withMissingEquipments.forEach(info -> elementsNotFoundReport.newReportNode()
                    .withMessageTemplate("security.analysis.server.contingencyEquipmentNotFound")
                    .withUntypedValue("elementsIds", String.join(", ", info.getNotFoundElements()))
                    .withUntypedValue("contingencyId", info.getId())
                    .withSeverity(TypedValue.WARN_SEVERITY)
                    .add());
        }
    }

    private static void logContingencyEquipmentsNotConnected(ReportNode reportNode, List<ContingencyInfos> contingencyInfos) {
        List<ContingencyInfos> withDisconnectedEquipments = contingencyInfos.stream()
                .filter(info -> info.getNotConnectedElements() != null && !info.getNotConnectedElements().isEmpty()).toList();
        if (!withDisconnectedEquipments.isEmpty()) {
            ReportNode elementsNotConnectedReport = reportNode.newReportNode()
                    .withMessageTemplate("security.analysis.server.notConnectedEquipments")
                    .add();
            withDisconnectedEquipments.forEach(info -> elementsNotConnectedReport.newReportNode()
                    .withMessageTemplate("security.analysis.server.contingencyEquipmentNotConnected")
                    .withUntypedValue("elementsIds", String.join(", ", info.getNotConnectedElements()))
                    .withUntypedValue("contingencyId", info.getId())
                    .withSeverity(TypedValue.WARN_SEVERITY)
                    .add());
        }
    }

    private static void logNoContingencies(ReportNode reportNode) {
        reportNode.newReportNode()
                .withMessageTemplate("security.analysis.server.noContingency")
                .withSeverity(TypedValue.WARN_SEVERITY)
                .add();
    }
}
