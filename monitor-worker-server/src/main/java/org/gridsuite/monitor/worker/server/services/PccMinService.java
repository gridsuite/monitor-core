package org.gridsuite.monitor.worker.server.services;

import com.powsybl.commons.PowsyblException;
import com.powsybl.iidm.network.Bus;
import com.powsybl.iidm.network.Network;
import org.gridsuite.filter.dto.identifierlistfilter.IdentifiableAttributes;
import org.gridsuite.monitor.worker.server.clients.PccMinRestClient;
import org.gridsuite.monitor.worker.server.dto.parameters.pccmin.PccminParametersInfos;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;

import java.util.*;
import java.util.stream.StreamSupport;

/**
 * @author Khouloud Kessemtini {@literal <khouloud.kessemtini at rte-france.com>}
 */
@Service
public class PccMinService {

    private static final int LIMIT_EXCEEDED_NUMBER = 1400;

    private final FilterService filterService;
    private final PccMinRestClient pccMinRestClient;

    public PccMinService(FilterService filterService, PccMinRestClient pccMinRestClient) {
        this.filterService = filterService;
        this.pccMinRestClient = pccMinRestClient;
    }

    public List<String> extractBusesIdsFromVoltageLevels(
            Network network,
            UUID pccMinParametersUuid) {

        PccminParametersInfos pccminParametersInfos =
                pccMinRestClient.getParameters(pccMinParametersUuid);

        if (pccminParametersInfos != null) {
            ensureReferencedFilterExists(pccminParametersInfos);

            List<IdentifiableAttributes> identifiableAttributes =
                    filterService.evaluateFilter(
                            network,
                            pccminParametersInfos.filters().getFirst());

            if (identifiableAttributes.size() > LIMIT_EXCEEDED_NUMBER) {
                throw new PowsyblException("Number of voltage levels (" + identifiableAttributes.size()
                        + ") exceeds the limit (" + LIMIT_EXCEEDED_NUMBER + ")");
            }

            return identifiableAttributes.stream()
                    .map(IdentifiableAttributes::getId)
                    .map(network::getVoltageLevel)
                    .filter(Objects::nonNull)
                    .flatMap(voltageLevel ->
                            StreamSupport.stream(
                                    voltageLevel.getBusView().getBuses().spliterator(),
                                    false))
                    .map(Bus::getId)
                    .toList();
        }

        return Collections.emptyList();
    }

    private void ensureReferencedFilterExists(PccminParametersInfos parameterInfos) {
        if (CollectionUtils.isEmpty(parameterInfos.filters())) {
            throw new PowsyblException("No provided filter");
        }
        // PCC min param has only one filter in the list
        UUID filterId = parameterInfos.filters().getFirst();
        filterService.ensureFilterExists(filterId);
    }
}
