/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.gridsuite.monitor.worker.server.process.shortcircuit.steps;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.powsybl.commons.PowsyblException;
import com.powsybl.commons.report.ReportNode;
import com.powsybl.commons.report.TypedValue;
import com.powsybl.computation.local.LocalComputationManager;
import com.powsybl.iidm.network.Identifiable;
import com.powsybl.iidm.network.Network;
import com.powsybl.shortcircuit.Fault;
import com.powsybl.shortcircuit.ShortCircuitAnalysis;
import com.powsybl.shortcircuit.ShortCircuitAnalysisResult;
import com.powsybl.shortcircuit.ShortCircuitParameters;
import org.apache.commons.lang3.StringUtils;
import org.gridsuite.computation.dto.shortcircuit.PreparedShortCircuitParameters;
import org.gridsuite.computation.shortcircuit.ShortCircuitPostprocessor;
import org.gridsuite.computation.shortcircuit.ShortCircuitPreprocessor;
import org.gridsuite.monitor.commons.types.processconfig.ShortCircuitConfig;
import org.gridsuite.monitor.commons.types.result.ResultInfos;
import org.gridsuite.monitor.commons.types.result.ResultType;
import org.gridsuite.monitor.worker.server.clients.FilterRestClient;
import org.gridsuite.monitor.worker.server.clients.ShortCircuitRestClient;
import org.gridsuite.monitor.worker.server.core.context.ProcessStepExecutionContext;
import org.gridsuite.monitor.worker.server.core.exceptions.ProcessStepBusinessErrorCode;
import org.gridsuite.monitor.worker.server.core.exceptions.ProcessStepBusinessException;
import org.gridsuite.monitor.worker.server.core.process.AbstractProcessStep;
import org.gridsuite.monitor.worker.server.orchestrator.TaskManager;
import org.gridsuite.monitor.worker.server.process.shortcircuit.ShortCircuitStepType;
import org.gridsuite.monitor.worker.server.services.FileService;
import org.gridsuite.monitor.worker.server.services.S3Service;
import org.gridsuite.monitor.worker.server.utils.S3PathResolver;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * @author Caroline Jeandat {@literal <caroline.jeandat at rte-france.com>}
 */
@Component
public class ShortCircuitRunComputationStep extends AbstractProcessStep<ShortCircuitConfig> {
    private static final String DEBUG_FILENAME_PREFIX = "debug";

    private final ShortCircuitRestClient shortCircuitRestClient;
    private final FilterRestClient filterRestClient;
    private final ObjectMapper objectMapper;
    private final S3Service s3Service;
    private final FileService fileService;
    private final TaskManager taskManager;

    public ShortCircuitRunComputationStep(ShortCircuitRestClient shortCircuitRestClient,
                                          FilterRestClient filterRestClient,
                                          ObjectMapper objectMapper,
                                          S3Service s3Service,
                                          FileService fileService,
                                          TaskManager taskManager) {
        super(ShortCircuitStepType.RUN_SC_COMPUTATION);
        this.shortCircuitRestClient = shortCircuitRestClient;
        this.filterRestClient = filterRestClient;
        this.objectMapper = objectMapper;
        this.s3Service = s3Service;
        this.fileService = fileService;
        this.taskManager = taskManager;
    }

    @Override
    public void execute(ProcessStepExecutionContext<ShortCircuitConfig> context) {
        Network network = context.getNetwork();
        java.util.Objects.requireNonNull(network);
        PreparedShortCircuitParameters response = shortCircuitRestClient.getPreparedParameters(context.getConfig().shortCircuitParametersUuid());
        Map<String, String> specificParameters = ShortCircuitPreprocessor.normalizeSpecificParameters(response.specificParameters(), objectMapper,
                filterIds -> resolveFilterIds(filterIds, network), filterIds -> resolveBusFilterIds(filterIds, network));
        ShortCircuitParameters parameters = ShortCircuitPreprocessor.prepareParameters(response.parameters(), specificParameters, response.provider());
        ShortCircuitPreprocessor.prepareRunParameters(parameters, false);
        PreparedShortCircuitParameters prepared = new PreparedShortCircuitParameters(response.provider(), parameters, specificParameters);
        if (context.getDebugFileLocation() == null) {
            runComputation(context, network, prepared);
        } else {
            runComputationWithDebug(context, network, prepared);
        }
    }

    private Map<UUID, List<String>> resolveFilterIds(List<UUID> filterIds, Network network) {
        return filterRestClient.getStandaloneFilters(filterIds).entrySet().stream()
                .collect(Collectors.toMap(Map.Entry::getKey,
                        entry -> entry.getValue().evaluate(network).stream().map(Identifiable::getId).toList()));
    }

    private Map<UUID, List<String>> resolveBusFilterIds(List<UUID> filterIds, Network network) {
        return filterRestClient.getStandaloneFilters(filterIds).entrySet().stream()
                .collect(Collectors.toMap(Map.Entry::getKey,
                        entry -> ShortCircuitPreprocessor.toBusViewIds(entry.getValue().evaluate(network))));
    }

    private void runComputationWithDebug(ProcessStepExecutionContext<ShortCircuitConfig> context, Network network,
                                         PreparedShortCircuitParameters prepared) {
        fileService.withDebugDir(context.getProcessStepType(), debugDir -> {
            try {
                prepared.parameters().setDebugDir(debugDir.toString());
                runComputation(context, network, prepared);
            } finally {
                saveDebugFiles(context, debugDir);
            }
        });
    }

    private void runComputation(ProcessStepExecutionContext<ShortCircuitConfig> context, Network network,
                                PreparedShortCircuitParameters prepared) {
        List<Fault> faults = ShortCircuitPreprocessor.createAllBusFaults(network, prepared.specificParameters());
        checkInconsistentVoltageLevels(network, context.getReportNode());

        ShortCircuitAnalysisResult result = taskManager.runComputation(context.getProcessExecutionId(),
                () -> ShortCircuitAnalysis.find(prepared.provider()).runAsync(
                        network, faults, prepared.parameters(), LocalComputationManager.getDefault(), List.of(), context.getReportNode()));
        ResultInfos resultInfos = new ResultInfos(UUID.randomUUID(), ResultType.SHORT_CIRCUIT);
        var enrichedResult = ShortCircuitPostprocessor.process(result, network, null);
        shortCircuitRestClient.saveEnrichedResult(resultInfos.resultUUID(), enrichedResult);
        context.setResultInfos(resultInfos);
        if (ShortCircuitPostprocessor.hasNoShortCircuitData(enrichedResult.result())) {
            throw new ProcessStepBusinessException(ProcessStepBusinessErrorCode.SHORT_CIRCUIT_MISSING_EXTENSION_DATA,
                    "Missing short-circuit extension data");
        }
    }

    private void checkInconsistentVoltageLevels(Network network, ReportNode reportNode) {
        List<String> inconsistentVoltageLevels = ShortCircuitPreprocessor.findInconsistentVoltageLevels(network);
        if (!inconsistentVoltageLevels.isEmpty()) {
            reportNode.newReportNode()
                    .withMessageTemplate("monitor.worker.server.shortcircuit.step.error.VoltageLevelsWithWrongIscValuesSummarize")
                    .withUntypedValue("voltageLevels", StringUtils.join(inconsistentVoltageLevels, ", "))
                    .withSeverity(TypedValue.ERROR_SEVERITY)
                    .withTimestamp()
                    .add();
            throw new ProcessStepBusinessException(ProcessStepBusinessErrorCode.SHORT_CIRCUIT_INCONSISTENT_VOLTAGE_LEVELS,
                    "Some voltage levels have wrong isc values. Check out the logs to find which ones");
        }
    }

    protected void saveDebugFiles(ProcessStepExecutionContext<ShortCircuitConfig> context, Path debugDir) {
        String s3FileName = DEBUG_FILENAME_PREFIX + ".zip";
        Path debugParentDir = debugDir.getParent();
        Path debugDirPath = debugParentDir.resolve(debugDir.getFileName().toString());
        String s3Key = S3PathResolver.getProcessStepDebugFilePath(
                context.getDebugFileLocation(), context.getProcessStepType().getName(), context.getStepOrder(), s3FileName);

        try {
            s3Service.compressAndUploadToS3(debugDirPath, s3Key, s3FileName);
        } catch (IOException e) {
            throw new PowsyblException("An error occurred while saving debug file: " + e.getCause(), e);
        }
    }
}
