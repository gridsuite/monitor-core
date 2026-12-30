/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.gridsuite.monitor.worker.server.clients;

import com.powsybl.commons.PowsyblException;
import com.powsybl.loadflow.LoadFlowResult;
import org.gridsuite.computation.dto.loadflow.EnrichedLoadFlowResult;
import org.gridsuite.computation.dto.loadflow.PreparedLoadFlowParameters;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.util.Objects;
import java.util.UUID;

/**
 * @author Franck Lecuyer <franck.lecuyer at rte-france.com>
 */
@Service
public class LoadFlowRestClient {
    static final String LOADFLOW_API_VERSION = "v1";

    private final RestClient restClient;

    public LoadFlowRestClient(
        RestClient.Builder restClientBuilder,
        @Value("${gridsuite.services.loadflow-server.base-uri:http://loadflow-server/}") String loadFlowServerBaseUri) {
        this.restClient = restClientBuilder
            .baseUrl(loadFlowServerBaseUri + "/" + LOADFLOW_API_VERSION)
            .build();
    }

    public PreparedLoadFlowParameters getPreparedParameters(UUID loadFlowParametersUuid) {
        if (loadFlowParametersUuid == null) {
            throw new PowsyblException("Loadflow parameters UUID is null !!");
        }

        return restClient.get()
            .uri(uriBuilder -> uriBuilder.path("/parameters/{loadFlowParametersUuid}/prepared")
                .queryParam("withRatioTapChangers", false)
                .build(loadFlowParametersUuid))
            .retrieve()
            .body(PreparedLoadFlowParameters.class);
    }

    public UUID saveEnrichedResult(EnrichedLoadFlowResult result) {
        Objects.requireNonNull(result);
        return restClient.post()
            .uri("/results/enriched")
            .contentType(MediaType.APPLICATION_JSON)
            .body(result)
            .retrieve()
            .body(UUID.class);
    }

    public UUID saveResult(LoadFlowResult result) {
        Objects.requireNonNull(result);
        return restClient.post()
            .uri("/results")
            .contentType(MediaType.APPLICATION_JSON)
            .body(result)
            .retrieve()
            .body(UUID.class);
    }
}
