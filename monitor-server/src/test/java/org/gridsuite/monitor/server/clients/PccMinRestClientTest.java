/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.gridsuite.monitor.server.clients;

import org.assertj.core.api.AssertionsForClassTypes;
import org.gridsuite.monitor.server.services.result.ResultQueryParams;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.restclient.test.autoconfigure.RestClientTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.match.MockRestRequestMatchers;
import org.springframework.test.web.client.response.MockRestResponseCreators;
import org.springframework.web.client.RestClientException;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * @author khouloud Kessemtini {@literal <khouloud.kessemtini at rte-france.com>}
 */
@RestClientTest(PccMinRestClient.class)
@ContextConfiguration(classes = {PccMinRestClient.class})
class PccMinRestClientTest {

    private static final UUID RESULT_UUID = UUID.randomUUID();
    private static final String RESULT_BODY = "{\"status\":\"OK\"}";
    private static final String CSV_TRANSLATIONS = "{\"headers\":[\"col1\",\"col2\"],\"language\":\"en\"}";

    @Autowired
    private PccMinRestClient pccMinRestClient;

    @Autowired
    private MockRestServiceServer server;

    @AfterEach
    void tearDown() {
        server.verify();
    }

    @Test
    void getResultSuccess() {
        server.expect(MockRestRequestMatchers.method(HttpMethod.GET))
            .andExpect(MockRestRequestMatchers.requestTo("http://pcc-min-server/v1/results/" + RESULT_UUID))
            .andRespond(MockRestResponseCreators.withSuccess(RESULT_BODY, MediaType.TEXT_PLAIN));

        String result = pccMinRestClient.getResult(RESULT_UUID, new ResultQueryParams(null, Pageable.unpaged(), null));

        assertThat(result).isEqualTo(RESULT_BODY);
    }

    @Test
    void getPagedResultSuccess() {
        ResultQueryParams queryParams = new ResultQueryParams(null, PageRequest.of(1, 25, Sort.by(Sort.Direction.ASC, "faultId")), "[{\"field\":\"status\"}]");
        server.expect(MockRestRequestMatchers.method(HttpMethod.GET))
            .andExpect(MockRestRequestMatchers.requestTo(
                "http://pcc-min-server/v1/results/" + RESULT_UUID
                    + "?page=1&size=25&sort=faultId,asc&filters=%5B%7B%22field%22%3A%22status%22%7D%5D"
            ))
            .andRespond(MockRestResponseCreators.withSuccess(RESULT_BODY, MediaType.APPLICATION_JSON));

        String result = pccMinRestClient.getResult(RESULT_UUID, queryParams);

        assertThat(result).isEqualTo(RESULT_BODY);
    }

    @Test
    void getResultFailed() {
        server.expect(MockRestRequestMatchers.method(HttpMethod.GET))
            .andExpect(MockRestRequestMatchers.requestTo("http://pcc-min-server/v1/results/" + RESULT_UUID))
            .andRespond(MockRestResponseCreators.withServerError());

        ResultQueryParams resultQueryParams = new ResultQueryParams(null, Pageable.unpaged(), null);
        assertThatThrownBy(() -> pccMinRestClient.getResult(RESULT_UUID, resultQueryParams))
            .isInstanceOf(RestClientException.class);
    }

    @Test
    void exportResult() {
        server.expect(MockRestRequestMatchers.method(HttpMethod.POST))
            .andExpect(MockRestRequestMatchers.requestTo("http://pcc-min-server/v1/results/" + RESULT_UUID + "/csv"))
            .andRespond(MockRestResponseCreators.withSuccess(
                    RESULT_BODY.getBytes(),
                    MediaType.APPLICATION_OCTET_STREAM
            ));
        byte[] result = pccMinRestClient.exportResult(RESULT_UUID, new ResultQueryParams(null, Pageable.unpaged(), null), CSV_TRANSLATIONS);

        AssertionsForClassTypes.assertThat(result).isEqualTo(RESULT_BODY.getBytes());
    }

    @Test
    void deleteResultSuccess() {
        server.expect(MockRestRequestMatchers.method(HttpMethod.DELETE))
            .andExpect(MockRestRequestMatchers.requestTo("http://pcc-min-server/v1/results?resultsUuids=" + RESULT_UUID))
            .andRespond(MockRestResponseCreators.withSuccess());

        pccMinRestClient.deleteResult(RESULT_UUID);
    }

    @Test
    void deleteResultFailed() {
        server.expect(MockRestRequestMatchers.method(HttpMethod.DELETE))
            .andExpect(MockRestRequestMatchers.requestTo("http://pcc-min-server/v1/results?resultsUuids=" + RESULT_UUID))
            .andRespond(MockRestResponseCreators.withServerError());

        assertThatThrownBy(() -> pccMinRestClient.deleteResult(RESULT_UUID))
            .isInstanceOf(RestClientException.class);
    }
}
