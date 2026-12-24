/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.gridsuite.monitor.worker.server.services;

import com.powsybl.commons.PowsyblException;
import com.powsybl.iidm.network.IdentifiableType;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.test.EurostagTutorialExample1Factory;
import org.gridsuite.filter.dto.identifierlistfilter.IdentifiableAttributes;
import org.gridsuite.monitor.worker.server.clients.PccMinRestClient;
import org.gridsuite.monitor.worker.server.dto.parameters.pccmin.PccminParametersInfos;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * @author Khouloud Kessemtini <khouloud.kessemtini at rte-france.com>
 */
@ExtendWith(MockitoExtension.class)
class PccMinServiceTest {

    @Mock
    private FilterService filterService;

    @Mock
    private PccMinRestClient pccMinRestClient;

    private PccMinService pccMinService;

    private static final UUID PARAMETERS_UUID = UUID.randomUUID();
    private static final UUID FILTER_UUID = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        pccMinService = new PccMinService(filterService, pccMinRestClient);
    }

    @Test
    void extractBusesIdsFromVoltageLevelsShouldReturnEmptyListWhenParametersNotFound() {
        Network network = EurostagTutorialExample1Factory.create();
        when(pccMinRestClient.getParameters(PARAMETERS_UUID)).thenReturn(null);

        List<String> result = pccMinService.extractBusesIdsFromVoltageLevels(network, PARAMETERS_UUID);

        assertThat(result).isEmpty();
        verify(filterService, never()).ensureFilterExists(any());
        verify(filterService, never()).evaluateFilter(any(), any());
    }

    @Test
    void extractBusesIdsFromVoltageLevelsShouldThrowWhenNoFilterProvided() {
        Network network = EurostagTutorialExample1Factory.create();
        PccminParametersInfos parametersInfos = PccminParametersInfos.builder()
            .uuid(PARAMETERS_UUID)
            .filters(List.of())
            .build();
        when(pccMinRestClient.getParameters(PARAMETERS_UUID)).thenReturn(parametersInfos);

        assertThatThrownBy(() -> pccMinService.extractBusesIdsFromVoltageLevels(network, PARAMETERS_UUID))
            .isInstanceOf(PowsyblException.class)
            .hasMessageContaining("No provided filter");
    }

    @Test
    void extractBusesIdsFromVoltageLevelsShouldReturnBusesOfMatchingVoltageLevel() {
        Network network = EurostagTutorialExample1Factory.create();
        PccminParametersInfos parametersInfos = PccminParametersInfos.builder()
            .uuid(PARAMETERS_UUID)
            .filters(List.of(FILTER_UUID))
            .build();
        when(pccMinRestClient.getParameters(PARAMETERS_UUID)).thenReturn(parametersInfos);
        when(filterService.evaluateFilter(network, FILTER_UUID))
            .thenReturn(List.of(new IdentifiableAttributes("VLGEN", IdentifiableType.VOLTAGE_LEVEL, null)));

        List<String> result = pccMinService.extractBusesIdsFromVoltageLevels(network, PARAMETERS_UUID);

        assertThat(result).containsExactly(
            network.getVoltageLevel("VLGEN").getBusView().getBuses().iterator().next().getId());
        verify(filterService).ensureFilterExists(FILTER_UUID);
        verify(filterService).evaluateFilter(network, FILTER_UUID);
    }

    @Test
    void extractBusesIdsFromVoltageLevelsShouldIgnoreUnknownVoltageLevels() {
        Network network = EurostagTutorialExample1Factory.create();
        PccminParametersInfos parametersInfos = PccminParametersInfos.builder()
            .uuid(PARAMETERS_UUID)
            .filters(List.of(FILTER_UUID))
            .build();
        when(pccMinRestClient.getParameters(PARAMETERS_UUID)).thenReturn(parametersInfos);
        when(filterService.evaluateFilter(network, FILTER_UUID))
            .thenReturn(List.of(new IdentifiableAttributes("UNKNOWN_VL", IdentifiableType.VOLTAGE_LEVEL, null)));

        List<String> result = pccMinService.extractBusesIdsFromVoltageLevels(network, PARAMETERS_UUID);

        assertThat(result).isEmpty();
    }

    @Test
    void extractBusesIdsFromVoltageLevelsShouldThrowWhenLimitExceeded() {
        Network network = EurostagTutorialExample1Factory.create();
        PccminParametersInfos parametersInfos = PccminParametersInfos.builder()
            .uuid(PARAMETERS_UUID)
            .filters(List.of(FILTER_UUID))
            .build();
        when(pccMinRestClient.getParameters(PARAMETERS_UUID)).thenReturn(parametersInfos);
        List<IdentifiableAttributes> tooManyAttributes = IntStream.range(0, 1401)
            .mapToObj(i -> new IdentifiableAttributes("VLGEN", IdentifiableType.VOLTAGE_LEVEL, null))
            .toList();
        when(filterService.evaluateFilter(network, FILTER_UUID)).thenReturn(tooManyAttributes);

        assertThatThrownBy(() -> pccMinService.extractBusesIdsFromVoltageLevels(network, PARAMETERS_UUID))
            .isInstanceOf(PowsyblException.class)
            .hasMessageContaining("exceeds the limit");
    }
}
