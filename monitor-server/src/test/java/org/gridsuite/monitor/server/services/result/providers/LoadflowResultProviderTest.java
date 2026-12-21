/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.gridsuite.monitor.server.services.result.providers;

import org.gridsuite.monitor.commons.types.result.ResultType;
import org.gridsuite.monitor.server.clients.LoadflowRestClient;
import org.gridsuite.monitor.server.services.result.ResultQueryParams;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Pageable;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.mockito.Mockito.verifyNoMoreInteractions;

/**
 * @author Caroline Jeandat {@literal <caroline.jeandat at rte-france.com>}
 */
class LoadflowResultProviderTest {
    private final LoadflowRestClient loadflowRestClient = mock(LoadflowRestClient.class);
    private final LoadflowResultProvider provider = new LoadflowResultProvider(loadflowRestClient);

    @Test
    void getTypeShouldReturnLoadflow() {
        assertThat(provider.getType())
            .isEqualTo(ResultType.LOADFLOW);
    }

    @Test
    void getResultShouldDelegateToLoadflowService() {
        UUID id = UUID.randomUUID();
        String expected = "result";

        ResultQueryParams queryParams = new ResultQueryParams("LOADFLOW", Pageable.unpaged(), null);
        when(loadflowRestClient.getResult(id, queryParams)).thenReturn(expected);

        String result = provider.getResult(id, queryParams);

        assertThat(result).isEqualTo(expected);
        verify(loadflowRestClient).getResult(id, queryParams);
        verifyNoMoreInteractions(loadflowRestClient);
    }

    @Test
    void deleteResultShouldDelegateToLoadflowService() {
        UUID id = UUID.randomUUID();

        doNothing().when(loadflowRestClient).deleteResult(id);

        provider.deleteResult(id);

        verify(loadflowRestClient).deleteResult(id);
        verifyNoMoreInteractions(loadflowRestClient);
    }

    @Test
    void deleteResultsShouldDelegateToLoadflowRestClient() {
        java.util.List<UUID> ids = java.util.List.of(UUID.randomUUID(), UUID.randomUUID());

        provider.deleteResults(ids);

        verify(loadflowRestClient).deleteResults(ids);
        verifyNoMoreInteractions(loadflowRestClient);
    }
}
