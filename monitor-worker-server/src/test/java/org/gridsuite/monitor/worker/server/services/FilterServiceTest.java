/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.gridsuite.monitor.worker.server.services;

import com.powsybl.commons.PowsyblException;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.test.EurostagTutorialExample1Factory;
import org.gridsuite.filter.dto.AbstractFilter;
import org.gridsuite.filter.dto.identifierlistfilter.IdentifiableAttributes;
import org.gridsuite.filter.dto.identifierlistfilter.IdentifierListFilter;
import org.gridsuite.filter.dto.identifierlistfilter.IdentifierListFilterEquipmentAttributes;
import org.gridsuite.filter.utils.EquipmentType;
import org.gridsuite.modification.context.dto.FilterWithDistributionKeys;
import org.gridsuite.monitor.worker.server.clients.FilterRestClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

/**
 * @author Khouloud Kessemtini <khouloud.kessemtini at rte-france.com>
 */
@ExtendWith(MockitoExtension.class)
class FilterServiceTest {

    @Mock
    private FilterRestClient filterRestClient;

    private FilterService filterService;

    private static final UUID FILTER_UUID = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        filterService = new FilterService(filterRestClient);
    }

    @Test
    void getStandaloneFiltersShouldDelegateToFilterRestClient() {
        Map<UUID, org.gridsuite.filter.Filter> expected = Map.of();
        when(filterRestClient.getStandaloneFilters(List.of(FILTER_UUID))).thenReturn(expected);

        assertThat(filterService.getStandaloneFilters(List.of(FILTER_UUID))).isEqualTo(expected);

        verify(filterRestClient).getStandaloneFilters(List.of(FILTER_UUID));
        verifyNoMoreInteractions(filterRestClient);
    }

    @Test
    void getStandaloneFiltersWithDistributionKeysShouldDelegateToFilterRestClient() {
        Map<UUID, FilterWithDistributionKeys> expected = Map.of();
        when(filterRestClient.getStandaloneFiltersWithDistributionKeys(List.of(FILTER_UUID))).thenReturn(expected);

        assertThat(filterService.getStandaloneFiltersWithDistributionKeys(List.of(FILTER_UUID))).isEqualTo(expected);

        verify(filterRestClient).getStandaloneFiltersWithDistributionKeys(List.of(FILTER_UUID));
        verifyNoMoreInteractions(filterRestClient);
    }

    @Test
    void evaluateFilterShouldReturnMatchingIdentifiableAttributes() {
        Network network = EurostagTutorialExample1Factory.create();
        AbstractFilter filter = new IdentifierListFilter(FILTER_UUID, new Date(), EquipmentType.GENERATOR,
            List.of(new IdentifierListFilterEquipmentAttributes("GEN", 1.0)));
        when(filterRestClient.getFilters(List.of(FILTER_UUID))).thenReturn(List.of(filter));

        List<IdentifiableAttributes> result = filterService.evaluateFilter(network, FILTER_UUID);

        assertThat(result).extracting(IdentifiableAttributes::getId).containsExactly("GEN");
    }

    @Test
    void evaluateFilterShouldThrowWhenFilterDoesNotExist() {
        Network network = EurostagTutorialExample1Factory.create();
        when(filterRestClient.getFilters(List.of(FILTER_UUID))).thenReturn(List.of());

        assertThatThrownBy(() -> filterService.evaluateFilter(network, FILTER_UUID))
            .isInstanceOf(PowsyblException.class)
            .hasMessageContaining(FILTER_UUID.toString());
    }

    @Test
    void ensureFilterExistsShouldNotThrowWhenVoltageLevelFilterExists() {
        AbstractFilter filter = new IdentifierListFilter(FILTER_UUID, new Date(), EquipmentType.VOLTAGE_LEVEL,
            List.of(new IdentifierListFilterEquipmentAttributes("VLGEN", null)));
        when(filterRestClient.getFilters(List.of(FILTER_UUID))).thenReturn(List.of(filter));

        filterService.ensureFilterExists(FILTER_UUID);

        verify(filterRestClient).getFilters(List.of(FILTER_UUID));
    }

    @Test
    void ensureFilterExistsShouldThrowWhenNoVoltageLevelFilterFound() {
        AbstractFilter filter = new IdentifierListFilter(FILTER_UUID, new Date(), EquipmentType.GENERATOR,
            List.of(new IdentifierListFilterEquipmentAttributes("GEN", 1.0)));
        when(filterRestClient.getFilters(List.of(FILTER_UUID))).thenReturn(List.of(filter));

        assertThatThrownBy(() -> filterService.ensureFilterExists(FILTER_UUID))
            .isInstanceOf(PowsyblException.class)
            .hasMessageContaining(FILTER_UUID.toString());
    }

    @Test
    void ensureFilterExistsShouldThrowWhenFilterListIsEmpty() {
        when(filterRestClient.getFilters(List.of(FILTER_UUID))).thenReturn(List.of());

        assertThatThrownBy(() -> filterService.ensureFilterExists(FILTER_UUID))
            .isInstanceOf(PowsyblException.class)
            .hasMessageContaining(FILTER_UUID.toString());
    }
}
