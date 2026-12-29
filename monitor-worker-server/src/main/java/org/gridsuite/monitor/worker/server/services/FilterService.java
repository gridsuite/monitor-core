/**
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.gridsuite.monitor.worker.server.services;

import com.powsybl.commons.PowsyblException;
import com.powsybl.iidm.network.Network;
import org.gridsuite.actions.DefaultFilterLoader;
import org.gridsuite.filter.Filter;
import org.gridsuite.filter.FilterLoader;
import org.gridsuite.filter.dto.AbstractFilter;
import org.gridsuite.filter.dto.identifierlistfilter.IdentifiableAttributes;
import org.gridsuite.filter.utils.EquipmentType;
import org.gridsuite.filter.utils.FilterServiceUtils;
import org.gridsuite.modification.context.dto.FilterWithDistributionKeys;
import org.gridsuite.monitor.worker.server.clients.FilterRestClient;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * @author Franck Lecuyer <franck.lecuyer at rte-france.com>
 */
@Service
public class FilterService {
    private final FilterRestClient filterRestClient;
    private final FilterLoader filterLoader;

    public FilterService(FilterRestClient filterRestClient) {
        this.filterRestClient = filterRestClient;
        this.filterLoader = new DefaultFilterLoader(filterRestClient);
    }

    public Map<UUID, Filter> getStandaloneFilters(List<UUID> filtersUuids) {
        return filterRestClient.getStandaloneFilters(filtersUuids);
    }

    public Map<UUID, FilterWithDistributionKeys> getStandaloneFiltersWithDistributionKeys(List<UUID> filtersUuids) {
        return filterRestClient.getStandaloneFiltersWithDistributionKeys(filtersUuids);
    }

    /**
     * Evaluates a filter directly against the given in-memory network (loaded from case-server),
     * instead of delegating to filter-server, since the network is never persisted to network-store
     * and therefore has no networkUuid filter-server could resolve.
     */
    public List<IdentifiableAttributes> evaluateFilter(Network network, UUID filterUuid) {
        List<AbstractFilter> filters = filterRestClient.getFilters(List.of(filterUuid));
        if (filters.isEmpty()) {
            throw new PowsyblException("Filter does not exist: [" + filterUuid + "]");
        }
        return filters.getFirst().toFilter(filterLoader).evaluate(network).stream()
                .map(FilterServiceUtils::map)
                .toList();
    }

    public void ensureFilterExists(UUID filterId) {
        boolean isEmpty = filterRestClient.getFilters(List.of(filterId)).stream()
                .noneMatch(filter -> EquipmentType.VOLTAGE_LEVEL.equals(filter.getEquipmentType()));
        if (isEmpty) {
            throw new PowsyblException("Filter does not exist: [" + filterId + "]");
        }
    }

}
