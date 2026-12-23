/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.gridsuite.monitor.worker.server.services;

import com.powsybl.contingency.list.IdentifierContingencyList;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.identifiers.IdBasedNetworkElementIdentifier;
import com.powsybl.iidm.network.test.EurostagTutorialExample1Factory;
import com.powsybl.security.SecurityAnalysisParameters;
import org.gridsuite.actions.dto.contingency.AbstractContingencyList;
import org.gridsuite.actions.dto.contingency.IdBasedContingencyList;
import org.gridsuite.computation.dto.securityanalysis.PreparedSecurityAnalysisParameters;
import org.gridsuite.monitor.worker.server.clients.ActionsRestClient;
import org.gridsuite.monitor.worker.server.clients.FilterRestClient;
import org.gridsuite.monitor.worker.server.clients.SecurityAnalysisRestClient;
import org.gridsuite.monitor.worker.server.core.exceptions.ProcessStepBusinessErrorCode;
import org.gridsuite.monitor.worker.server.core.exceptions.ProcessStepBusinessException;
import org.gridsuite.monitor.worker.server.dto.parameters.securityanalysis.SecurityAnalysisInputData;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SecurityAnalysisParametersServiceTest {
    @Mock
    private SecurityAnalysisRestClient securityAnalysisRestClient;
    @Mock
    private ActionsRestClient actionsRestClient;
    @Mock
    private FilterRestClient filterRestClient;

    private SecurityAnalysisParametersService service;

    @BeforeEach
    void setUp() {
        service = new SecurityAnalysisParametersService(securityAnalysisRestClient, actionsRestClient, filterRestClient);
    }

    @Test
    void usesServerPreparedParametersAndEvaluatesContingencies() {
        UUID securityAnalysisParametersUuid = UUID.randomUUID();
        UUID loadFlowParametersUuid = UUID.randomUUID();
        UUID contingencyListUuid = UUID.randomUUID();
        Network network = EurostagTutorialExample1Factory.create();
        SecurityAnalysisParameters preparedParameters = new SecurityAnalysisParameters();
        PreparedSecurityAnalysisParameters prepared = new PreparedSecurityAnalysisParameters(
                "OpenLoadFlow", preparedParameters, List.of(contingencyListUuid), List.of());
        IdBasedContingencyList contingencyList = new IdBasedContingencyList(contingencyListUuid, Instant.now(),
                new IdentifierContingencyList("c1", List.of(new IdBasedNetworkElementIdentifier("GEN", "c1"))));
        when(securityAnalysisRestClient.getPreparedParameters(securityAnalysisParametersUuid, loadFlowParametersUuid)).thenReturn(prepared);
        when(actionsRestClient.getPersistentContingencyLists(List.of(contingencyListUuid))).thenReturn(List.<AbstractContingencyList>of(contingencyList));

        SecurityAnalysisInputData result = service.buildSecurityAnalysisInputData(securityAnalysisParametersUuid, loadFlowParametersUuid, network);

        assertThat(result.securityAnalysisParameters()).isSameAs(preparedParameters);
        assertThat(result.provider()).isEqualTo("OpenLoadFlow");
        assertThat(result.contingencyInfos()).extracting(info -> info.getContingency().getId()).containsExactly("c1");
        verify(securityAnalysisRestClient).getPreparedParameters(securityAnalysisParametersUuid, loadFlowParametersUuid);
        verify(actionsRestClient).getPersistentContingencyLists(List.of(contingencyListUuid));
    }

    @Test
    void rejectsParametersWithoutContingencyLists() {
        UUID securityAnalysisParametersUuid = UUID.randomUUID();
        UUID loadFlowParametersUuid = UUID.randomUUID();
        when(securityAnalysisRestClient.getPreparedParameters(securityAnalysisParametersUuid, loadFlowParametersUuid))
                .thenReturn(new PreparedSecurityAnalysisParameters("OpenLoadFlow", new SecurityAnalysisParameters(), List.of(), List.of()));

        assertThatThrownBy(() -> service.buildSecurityAnalysisInputData(securityAnalysisParametersUuid, loadFlowParametersUuid,
                EurostagTutorialExample1Factory.create()))
                .isInstanceOfSatisfying(ProcessStepBusinessException.class, exception ->
                        assertThat(exception.getBusinessErrorCode()).isEqualTo(ProcessStepBusinessErrorCode.SECURITY_ANALYSIS_CONTINGENCY_LIST_CONFIG_EMPTY))
                .hasMessage("The configuration does not contain any contingency.");

        verifyNoInteractions(actionsRestClient);
    }
}
