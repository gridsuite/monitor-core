/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.gridsuite.monitor.server.clients;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.gridsuite.monitor.server.services.result.ResultQueryParams;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestClassOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.client.RestClientTest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.match.MockRestRequestMatchers;
import org.springframework.test.web.client.response.MockRestResponseCreators;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.AssertionsForClassTypes.assertThat;

/**
 * @author Kevin Le Saulnier <kevin.le-saulnier at rte-france.com>
 */
@RestClientTest(DirectoryRestClient.class)
@ContextConfiguration(classes = { DirectoryRestClient.class })
public class DirectoryRestClientTest {
    @Autowired
    private DirectoryRestClient directoryRestClient;

    @Autowired
    private MockRestServiceServer server;

    @Autowired
    ObjectMapper objectMapper;

    @AfterEach
    void tearDown() {
        server.verify();
    }

    @Test
    void getResult() throws JsonProcessingException {
        UUID configUuid = UUID.randomUUID();
        Map<UUID, String> expectedResult = Map.of(configUuid, "configName");
        String resultBody = objectMapper.writeValueAsString(expectedResult);
        server.expect(MockRestRequestMatchers.method(HttpMethod.GET))
            .andExpect(MockRestRequestMatchers.requestTo(
                "http://directory-server/v1/elements/names?ids=" + configUuid + "&strictMode=false"
            ))
            .andRespond(MockRestResponseCreators.withSuccess(
                resultBody,
                MediaType.APPLICATION_JSON
            ));

        Map<UUID, String> result = directoryRestClient.getElementNames(List.of(configUuid));

        assertThat(result).isEqualTo(expectedResult);
    }

    @Test
    void getResultWithServerException() {
        UUID configUuid = UUID.randomUUID();
        server.expect(MockRestRequestMatchers.method(HttpMethod.GET))
            .andExpect(MockRestRequestMatchers.requestTo(
                "http://directory-server/v1/elements/names?ids=" + configUuid + "&strictMode=false"
            ))
            .andRespond(MockRestResponseCreators.withServerError());

        assertThat(directoryRestClient.getElementNames(List.of(configUuid))).isEqualTo(Collections.emptyMap());
    }

    @Test
    void getResultOfEmptyList() {
        assertThat(directoryRestClient.getElementNames(List.of())).isEqualTo(Map.of());
    }
}
