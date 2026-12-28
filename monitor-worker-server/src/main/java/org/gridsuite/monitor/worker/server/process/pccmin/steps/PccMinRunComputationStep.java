/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.gridsuite.monitor.worker.server.process.pccmin.steps;

import com.powsybl.commons.PowsyblException;
import com.powsybl.commons.report.TypedValue;
import com.powsybl.computation.local.LocalComputationManager;
import com.powsybl.iidm.network.Bus;
import com.powsybl.iidm.network.Network;
import com.powsybl.shortcircuit.FaultResult;
import com.powsybl.shortcircuit.ShortCircuitParameters;
import lombok.Getter;
import org.gridsuite.filter.dto.identifierlistfilter.IdentifiableAttributes;
import org.gridsuite.monitor.commons.types.processconfig.PccMinConfig;
import org.gridsuite.monitor.commons.types.result.ResultInfos;
import org.gridsuite.monitor.commons.types.result.ResultType;
import org.gridsuite.monitor.worker.server.clients.PccMinRestClient;
import org.gridsuite.monitor.worker.server.clients.ShortCircuitRestClient;
import org.gridsuite.monitor.worker.server.core.context.ProcessStepExecutionContext;
import org.gridsuite.monitor.worker.server.core.process.AbstractProcessStep;
import org.gridsuite.monitor.worker.server.dto.parameters.shortcircuit.ShortCircuitParametersInfos;
import org.gridsuite.monitor.worker.server.orchestrator.TaskManager;
import org.gridsuite.monitor.worker.server.process.pccmin.PccMinStepType;
import org.gridsuite.monitor.worker.server.services.*;
import org.gridsuite.monitor.worker.server.utils.S3PathResolver;
import org.gridsuite.powsybl.extras.scpmin.api.ScpMinProvider;
import org.gridsuite.powsybl.extras.scpmin.api.dto.ScpMinResult;
import org.gridsuite.powsybl.extras.scpmin.api.dto.SingleScpMinResult;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Collectors;

/**
 * @author khouloud Kessemtini <khouloud.kessemtini at rte-france.com>
 */
@Component
public class PccMinRunComputationStep extends AbstractProcessStep<PccMinConfig> {
    private final ShortCircuitParametersService shortCircuitParametersService;
    private final ShortCircuitRestClient shortCircuitRestClient;
    private final PccMinRestClient pccMinRestClient;
    private final PccMinService pccMinService;
    private final FilterService filterService;
    private final S3Service s3Service;
    private final FileService fileService;
    private final TaskManager taskManager;
    @Getter
    private final String shortCircuitDefaultProvider;

    @Getter
    private final String pccMinDefaultProvider;

    private static final String DEBUG_FILENAME_PREFIX = "debug";

    public PccMinRunComputationStep(
            ShortCircuitParametersService shortCircuitParametersService,
            ShortCircuitRestClient shortCircuitRestClient,
            PccMinRestClient pccMinRestClient,
            PccMinService pccMinService, FilterService filterService,
            S3Service s3Service,
            FileService fileService,
            TaskManager taskManager,
            @Value("${shortcircuit-analysis.short-circuit-default-provider}") String shortCircuitDefaultProvider,
            @Value("${shortcircuit-analysis.scp-min-default-provider}") String pccMinDefaultProvider) {
        super(PccMinStepType.RUN_PCC_MIN_COMPUTATION);
        this.shortCircuitParametersService = shortCircuitParametersService;
        this.shortCircuitRestClient = shortCircuitRestClient;
        this.pccMinRestClient = pccMinRestClient;
        this.pccMinService = pccMinService;
        this.filterService = filterService;
        this.s3Service = s3Service;
        this.fileService = fileService;
        this.taskManager = taskManager;
        this.shortCircuitDefaultProvider = shortCircuitDefaultProvider;
        this.pccMinDefaultProvider = pccMinDefaultProvider;
    }

    @Override
    public void execute(ProcessStepExecutionContext<PccMinConfig> context) {
        Objects.requireNonNull(context.getNetwork());

        ShortCircuitParametersInfos shortCircuitParametersInfos = shortCircuitRestClient.getParameters(context.getConfig().shortCircuitParametersUuid());

        String shortCircuitProvider = shortCircuitParametersInfos.getProvider() != null ? shortCircuitParametersInfos.getProvider() : getShortCircuitDefaultProvider();
        Map<String, String> specificParameters = shortCircuitParametersInfos.getSpecificParametersPerProvider().get(shortCircuitProvider);

        ShortCircuitParameters commonParameters = shortCircuitParametersService.buildParameters(shortCircuitParametersInfos, shortCircuitProvider, specificParameters);

        String pccMinProvider = getPccMinDefaultProvider();
        if (context.getDebugFileLocation() == null) {
            runComputation(context, pccMinProvider, commonParameters);
        } else {
            runComputationWithDebug(context, pccMinProvider, commonParameters);
        }
    }

    private void runComputationWithDebug(ProcessStepExecutionContext<PccMinConfig> context, String provider,
                                        ShortCircuitParameters parameters) {
        fileService.withDebugDir(context.getProcessStepType(), debugDir -> {
            try {
                parameters.setDebugDir(debugDir.toString());
                runComputation(context, provider, parameters);
            } finally {
                saveDebugFiles(context, debugDir);
            }
        });
    }

    private void runComputation(ProcessStepExecutionContext<PccMinConfig> context, String provider,
                                ShortCircuitParameters shortCircuitParameters) {

        List<String>  busesIds = context.getConfig().pccMinParametersUuid() == null
                ? List.of()
                : pccMinService.extractBusesIdsFromVoltageLevels(
                context.getNetwork(),
                context.getConfig().pccMinParametersUuid()
        );

        if (busesIds.isEmpty()) {
            logNoVoltageLevelBuses(context);
            saveResult(context, new ScpMinResult(List.of(), FaultResult.Status.FAILURE));
            return;
        }

        ScpMinResult scpMinResult = taskManager.runComputation(context.getProcessExecutionId(),
                () -> ScpMinProvider.find(provider).runAsync(
                        context.getNetwork(),
                        busesIds,
                        shortCircuitParameters,
                        LocalComputationManager.getDefault(),
                        context.getReportNode()));

        saveResult(context, scpMinResult);
    }

    private void saveResult(ProcessStepExecutionContext<PccMinConfig> context, ScpMinResult scpMinResult) {
        ResultInfos resultInfos = new ResultInfos(UUID.randomUUID(), ResultType.PCC_MIN);
        pccMinRestClient.saveResult(resultInfos.resultUUID(), scpMinResult);
        context.setResultInfos(resultInfos);
    }

    private void logNoVoltageLevelBuses(ProcessStepExecutionContext<PccMinConfig> context) {
        context.getReportNode().newReportNode()
                .withMessageTemplate("monitor.worker.server.pccmin.step.warning.noVoltageLevelBuses")
                .withSeverity(TypedValue.WARN_SEVERITY)
                .withTimestamp()
                .add();
    }

    protected void saveDebugFiles(ProcessStepExecutionContext<PccMinConfig> context, Path debugDir) {
        String s3FileName = DEBUG_FILENAME_PREFIX + ".zip";
        Path debugParentDir = debugDir.getParent();
        Path debugDirPath = debugParentDir.resolve(debugDir.getFileName().toString());
        String s3Key = S3PathResolver.getProcessStepDebugFilePath(
            context.getDebugFileLocation(),
            context.getProcessStepType().getName(),
            context.getStepOrder(),
            s3FileName);

        try {
            s3Service.compressAndUploadToS3(debugDirPath, s3Key, s3FileName);
        } catch (IOException e) {
            throw new PowsyblException("An error occurred while saving debug file: " + e.getCause(), e);
        }
    }
}
