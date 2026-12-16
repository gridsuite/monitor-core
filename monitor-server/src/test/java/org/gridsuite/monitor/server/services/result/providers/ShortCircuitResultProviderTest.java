/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.gridsuite.monitor.server.services.result.providers;

import org.gridsuite.monitor.commons.types.result.ResultType;
import org.gridsuite.monitor.server.clients.ShortCircuitRestClient;
import org.gridsuite.monitor.server.services.result.ResultQueryParams;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/**
 * @author Caroline Jeandat {@literal <caroline.jeandat at rte-france.com>}
 */
class ShortCircuitResultProviderTest {
    private final ShortCircuitRestClient shortCircuitRestClient = mock(ShortCircuitRestClient.class);
    private final ShortCircuitResultProvider provider = new ShortCircuitResultProvider(shortCircuitRestClient);

    @Test
    void getTypeShouldReturnShortCircuit() {
        assertThat(provider.getType())
            .isEqualTo(ResultType.SHORT_CIRCUIT);
    }

    @Test
    void getResultShouldDelegateToShortCircuitService() {
        UUID id = UUID.randomUUID();
        String expected = "result";

        ResultQueryParams queryParams = new ResultQueryParams("ALL_BUSES", Pageable.unpaged(), null);
        when(shortCircuitRestClient.getResult(id, queryParams)).thenReturn(expected);

        String result = provider.getResult(id, queryParams);

        assertThat(result).isEqualTo(expected);
        verify(shortCircuitRestClient).getResult(id, queryParams);
        verifyNoMoreInteractions(shortCircuitRestClient);
    }

    @Test
    void getPagedResultShouldDelegateQueryToShortCircuitService() {
        UUID id = UUID.randomUUID();
        ResultQueryParams queryParams = new ResultQueryParams("ALL_BUSES", PageRequest.of(0, 25, Sort.unsorted()), null);
        when(shortCircuitRestClient.getResult(id, queryParams)).thenReturn("paged-result");

        assertThat(provider.getResult(id, queryParams)).isEqualTo("paged-result");

        verify(shortCircuitRestClient).getResult(id, queryParams);
        verifyNoMoreInteractions(shortCircuitRestClient);
    }

    @Test
    void deleteResultShouldDelegateToShortCircuitService() {
        UUID id = UUID.randomUUID();

        doNothing().when(shortCircuitRestClient).deleteResult(id);

        provider.deleteResult(id);

        verify(shortCircuitRestClient).deleteResult(id);
        verifyNoMoreInteractions(shortCircuitRestClient);
    }

    @Test
    void exportResultShouldDelegateQueryToShortCircuitService() {
        UUID id = UUID.randomUUID();
        ResultQueryParams queryParams = new ResultQueryParams("ALL_BUSES", PageRequest.of(0, 25, Sort.unsorted()), null);
        when(shortCircuitRestClient.exportResult(id, queryParams, "")).thenReturn("result".getBytes());

        assertThat(provider.exportResult(id, queryParams, "")).isEqualTo("result".getBytes());

        verify(shortCircuitRestClient).exportResult(id, queryParams, "");
        verifyNoMoreInteractions(shortCircuitRestClient);
    }

    @Test
    void deleteResultsShouldDelegateToShortCircuitRestClient() {
        java.util.List<UUID> ids = java.util.List.of(UUID.randomUUID(), UUID.randomUUID());

        provider.deleteResults(ids);

        verify(shortCircuitRestClient).deleteResults(ids);
        verifyNoMoreInteractions(shortCircuitRestClient);
    }
}
