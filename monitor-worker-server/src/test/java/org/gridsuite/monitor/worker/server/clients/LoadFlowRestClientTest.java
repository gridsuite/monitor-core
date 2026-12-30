/**
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.gridsuite.monitor.worker.server.clients;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.powsybl.loadflow.LoadFlowParameters;
import com.powsybl.loadflow.LoadFlowResult;
import com.powsybl.loadflow.LoadFlowResultImpl;
import com.powsybl.openloadflow.OpenLoadFlowParameters;
import org.gridsuite.computation.dto.loadflow.EnrichedLoadFlowResult;
import org.gridsuite.computation.dto.loadflow.PreparedLoadFlowParameters;
import org.gridsuite.monitor.worker.server.config.MonitorWorkerConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.restclient.test.autoconfigure.RestClientTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.match.MockRestRequestMatchers;
import org.springframework.test.web.client.response.MockRestResponseCreators;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.RestClientException;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;

/**
 * @author Franck Lecuyer <franck.lecuyer at rte-france.com>
 */
@RestClientTest(LoadFlowRestClient.class)
@Import(MonitorWorkerConfig.class)
class LoadFlowRestClientTest {
    @Autowired
    private LoadFlowRestClient loadFlowRestClient;

    @Autowired
    private MockRestServiceServer server;

    @Autowired
    private ObjectMapper objectMapper;

    private static final UUID RESULT_UUID = UUID.randomUUID();
    private static final UUID PARAMETERS_UUID = UUID.randomUUID();
    private static final UUID PARAMETERS_ERROR_UUID = UUID.randomUUID();

    @AfterEach
    void tearDown() {
        server.verify();
    }

    @Test
    void getPreparedParameters() throws JsonProcessingException {
        LoadFlowParameters parameters = new LoadFlowParameters();
        OpenLoadFlowParameters.create(parameters).setPlausibleActivePowerLimit(5000.0);
        PreparedLoadFlowParameters expectedParameters = new PreparedLoadFlowParameters("OpenLoadFlow", parameters);

        server.expect(MockRestRequestMatchers.method(HttpMethod.GET))
            .andExpect(MockRestRequestMatchers.requestTo(
                "http://loadflow-server/v1/parameters/" + PARAMETERS_UUID + "/prepared?withRatioTapChangers=false"))
            .andRespond(MockRestResponseCreators.withSuccess()
                .contentType(MediaType.APPLICATION_JSON)
                .body(objectMapper.writeValueAsString(expectedParameters)));

        PreparedLoadFlowParameters result = loadFlowRestClient.getPreparedParameters(PARAMETERS_UUID);

        assertThat(result).usingRecursiveComparison().isEqualTo(expectedParameters);
        assertThat(result.parameters().getExtension(OpenLoadFlowParameters.class).getPlausibleActivePowerLimit()).isEqualTo(5000.0);
    }

    @Test
    void getPreparedParametersNotFound() {
        server.expect(MockRestRequestMatchers.method(HttpMethod.GET))
            .andExpect(MockRestRequestMatchers.requestTo(
                "http://loadflow-server/v1/parameters/" + PARAMETERS_ERROR_UUID + "/prepared?withRatioTapChangers=false"))
            .andRespond(MockRestResponseCreators.withServerError());

        assertThatThrownBy(() -> loadFlowRestClient.getPreparedParameters(PARAMETERS_ERROR_UUID))
            .isInstanceOf(HttpServerErrorException.InternalServerError.class);
    }

    @Test
    void saveResult() throws JsonProcessingException {
        LoadFlowResult result = new LoadFlowResultImpl(true, Map.of(), "");

        server.expect(MockRestRequestMatchers.method(HttpMethod.POST))
            .andExpect(MockRestRequestMatchers.requestTo("http://loadflow-server/v1/results"))
            .andExpect(MockRestRequestMatchers.content().contentType(MediaType.APPLICATION_JSON))
            .andExpect(MockRestRequestMatchers.content().json(objectMapper.writeValueAsString(result)))
            .andRespond(MockRestResponseCreators.withSuccess()
                .contentType(MediaType.APPLICATION_JSON)
                .body(objectMapper.writeValueAsString(RESULT_UUID)));

        UUID returnedUuid = loadFlowRestClient.saveResult(result);

        assertThat(returnedUuid).isEqualTo(RESULT_UUID);
    }

    @Test
    void saveEnrichedResult() throws JsonProcessingException {
        LoadFlowResult result = new LoadFlowResultImpl(true, Map.of(), null, List.of());
        EnrichedLoadFlowResult enrichedResult = new EnrichedLoadFlowResult(result, List.of(), List.of(),
                List.of(), Map.of());

        String serializedResult = objectMapper.writeValueAsString(enrichedResult);
        assertThat(objectMapper.readValue(serializedResult, EnrichedLoadFlowResult.class))
                .usingRecursiveComparison().isEqualTo(enrichedResult);

        server.expect(MockRestRequestMatchers.method(HttpMethod.POST))
            .andExpect(MockRestRequestMatchers.requestTo("http://loadflow-server/v1/results/enriched"))
            .andExpect(MockRestRequestMatchers.content().contentType(MediaType.APPLICATION_JSON))
            .andExpect(MockRestRequestMatchers.content().json(objectMapper.writeValueAsString(enrichedResult)))
            .andRespond(MockRestResponseCreators.withSuccess()
                .contentType(MediaType.APPLICATION_JSON)
                .body(objectMapper.writeValueAsString(RESULT_UUID)));

        UUID returnedUuid = loadFlowRestClient.saveEnrichedResult(enrichedResult);

        assertThat(returnedUuid).isEqualTo(RESULT_UUID);
    }

    @Test
    void saveNullResultShouldReturnNullPointerException() {
        assertThatThrownBy(() -> loadFlowRestClient.saveResult(null))
            .isInstanceOf(NullPointerException.class);
    }

    @Test
    void saveResultFailed() {
        LoadFlowResult result = new LoadFlowResultImpl(true, Map.of(), "");

        server.expect(MockRestRequestMatchers.method(HttpMethod.POST))
            .andExpect(MockRestRequestMatchers.requestTo("http://loadflow-server/v1/results"))
            .andRespond(MockRestResponseCreators.withServerError());

        assertThatThrownBy(() -> loadFlowRestClient.saveResult(result))
            .isInstanceOf(RestClientException.class);
    }
}
