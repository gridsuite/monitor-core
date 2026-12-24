/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.gridsuite.monitor.server.services.result.providers;

import org.gridsuite.monitor.commons.types.result.ResultType;
import org.gridsuite.monitor.server.clients.PccMinRestClient;
import org.gridsuite.monitor.server.services.result.ResultQueryParams;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/**
 * @author khouloud Kessemtini {@literal <khouloud.kessemtini at rte-france.com>}
 */
class PccMinResultProviderTest {
    private final PccMinRestClient pccMinRestClient = mock(PccMinRestClient.class);
    private final PccMinResultProvider provider = new PccMinResultProvider(pccMinRestClient);

    @Test
    void getTypeShouldReturnPccMin() {
        assertThat(provider.getType())
            .isEqualTo(ResultType.PCC_MIN);
    }

    @Test
    void getResultShouldDelegateToPccMinService() {
        UUID id = UUID.randomUUID();
        String expected = "result";

        ResultQueryParams queryParams = new ResultQueryParams(null, Pageable.unpaged(), null);
        when(pccMinRestClient.getResult(id, queryParams)).thenReturn(expected);

        String result = provider.getResult(id, queryParams);

        assertThat(result).isEqualTo(expected);
        verify(pccMinRestClient).getResult(id, queryParams);
        verifyNoMoreInteractions(pccMinRestClient);
    }

    @Test
    void getPagedResultShouldDelegateQueryToPccMinService() {
        UUID id = UUID.randomUUID();
        ResultQueryParams queryParams = new ResultQueryParams(null, PageRequest.of(0, 25, Sort.unsorted()), null);
        when(pccMinRestClient.getResult(id, queryParams)).thenReturn("paged-result");

        assertThat(provider.getResult(id, queryParams)).isEqualTo("paged-result");

        verify(pccMinRestClient).getResult(id, queryParams);
        verifyNoMoreInteractions(pccMinRestClient);
    }

    @Test
    void deleteResultShouldDelegateToPccMinService() {
        UUID id = UUID.randomUUID();

        doNothing().when(pccMinRestClient).deleteResult(id);

        provider.deleteResult(id);

        verify(pccMinRestClient).deleteResult(id);
        verifyNoMoreInteractions(pccMinRestClient);
    }

    @Test
    void exportResultShouldDelegateQueryToPccMinService() {
        UUID id = UUID.randomUUID();
        ResultQueryParams queryParams = new ResultQueryParams(null, PageRequest.of(0, 25, Sort.unsorted()), null);
        when(pccMinRestClient.exportResult(id, queryParams, "")).thenReturn("result".getBytes());

        assertThat(provider.exportResult(id, queryParams, "")).isEqualTo("result".getBytes());

        verify(pccMinRestClient).exportResult(id, queryParams, "");
        verifyNoMoreInteractions(pccMinRestClient);
    }
}
