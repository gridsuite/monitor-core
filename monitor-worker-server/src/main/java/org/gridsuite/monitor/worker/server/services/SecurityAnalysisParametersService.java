/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.gridsuite.monitor.worker.server.services;

import com.powsybl.iidm.network.Network;
import org.gridsuite.actions.ContingencyListEvaluator;
import org.gridsuite.actions.dto.contingency.AbstractContingencyList;
import org.gridsuite.actions.dto.evaluation.ContingencyInfos;
import org.gridsuite.computation.dto.securityanalysis.PreparedSecurityAnalysisParameters;
import org.gridsuite.computation.securityanalysis.SecurityAnalysisPreprocessor;
import org.gridsuite.monitor.worker.server.clients.ActionsRestClient;
import org.gridsuite.monitor.worker.server.clients.FilterRestClient;
import org.gridsuite.monitor.worker.server.clients.SecurityAnalysisRestClient;
import org.gridsuite.monitor.worker.server.core.exceptions.ProcessStepBusinessErrorCode;
import org.gridsuite.monitor.worker.server.core.exceptions.ProcessStepBusinessException;
import org.gridsuite.monitor.worker.server.dto.parameters.securityanalysis.SecurityAnalysisInputData;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * @author Franck Lecyer <franck.lecuyer at rte-france.com>
 */
@Service
public class SecurityAnalysisParametersService {
    private final SecurityAnalysisRestClient securityAnalysisRestClient;
    private final ActionsRestClient actionsRestClient;
    private final FilterRestClient filterRestClient;

    public SecurityAnalysisParametersService(SecurityAnalysisRestClient securityAnalysisRestClient,
                                             ActionsRestClient actionsRestClient,
                                             FilterRestClient filterRestClient) {
        this.securityAnalysisRestClient = securityAnalysisRestClient;
        this.actionsRestClient = actionsRestClient;
        this.filterRestClient = filterRestClient;
    }

    public SecurityAnalysisInputData buildSecurityAnalysisInputData(UUID securityAnalysisParametersUuid, UUID loadflowParametersUuid, Network network) {
        PreparedSecurityAnalysisParameters prepared = securityAnalysisRestClient.getPreparedParameters(securityAnalysisParametersUuid, loadflowParametersUuid);
        if (prepared.contingencyListUuids() == null || prepared.contingencyListUuids().isEmpty()) {
            throw new ProcessStepBusinessException(ProcessStepBusinessErrorCode.SECURITY_ANALYSIS_CONTINGENCY_LIST_CONFIG_EMPTY,
                    "The configuration does not contain any contingency.");
        }
        List<AbstractContingencyList> persistentContingencyLists = actionsRestClient.getPersistentContingencyLists(prepared.contingencyListUuids());
        ContingencyListEvaluator evaluator = new ContingencyListEvaluator(filterRestClient);
        List<ContingencyInfos> contingencyInfos = new ArrayList<>();
        persistentContingencyLists.forEach(contingencyList -> contingencyInfos.addAll(evaluator.evaluateContingencyList(contingencyList, network)));
        return new SecurityAnalysisInputData(prepared.parameters(), contingencyInfos,
                prepared.provider(), SecurityAnalysisPreprocessor.createLimitReductions(prepared.limitReductions()));
    }
}
