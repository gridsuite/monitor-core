/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.gridsuite.monitor.worker.server.process.shortcircuit.steps;

import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.test.EurostagTutorialExample1Factory;
import org.gridsuite.computation.shortcircuit.ShortCircuitPreprocessor;
import org.gridsuite.filter.IdentifierListFilter;
import org.gridsuite.filter.utils.EquipmentType;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * @author Radouane Khouadri <radouane.khouadri_externe at rte-france.com>
 */
class ShortCircuitBusFilterTest {
    @Test
    void resolvesVoltageLevelFilterToAllItsBusViewBuses() {
        Network network = EurostagTutorialExample1Factory.create();
        var voltageLevel = network.getVoltageLevel("VLGEN");
        voltageLevel.getBusBreakerView().newBus().setId("extra-bus").add();
        voltageLevel.newLoad().setId("extra-load").setBus("extra-bus").setConnectableBus("extra-bus").setP0(10).setQ0(1).add();
        var expectedBusIds = voltageLevel.getBusView().getBusStream().map(bus -> bus.getId()).collect(Collectors.toSet());
        assertTrue(expectedBusIds.size() > 1);
        var filter = new IdentifierListFilter(EquipmentType.VOLTAGE_LEVEL, Set.of(voltageLevel.getId()));

        assertEquals(expectedBusIds, Set.copyOf(ShortCircuitPreprocessor.toBusViewIds(filter.evaluate(network))));
    }

    @Test
    void resolvesBusBreakerBusToBusViewId() {
        Network network = EurostagTutorialExample1Factory.create();
        var busBreakerBus = network.getBusBreakerView().getBusStream().findFirst().orElseThrow();
        String expectedId = busBreakerBus.getVoltageLevel().getBusView().getMergedBus(busBreakerBus.getId()).getId();

        assertEquals(List.of(expectedId), ShortCircuitPreprocessor.toBusViewIds(List.of(busBreakerBus)));
    }
}
