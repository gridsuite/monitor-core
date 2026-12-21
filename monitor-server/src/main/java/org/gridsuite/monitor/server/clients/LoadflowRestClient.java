/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.gridsuite.monitor.server.clients;

import org.gridsuite.monitor.server.services.result.ResultQueryParams;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.UUID;

/**
 * @author Caroline Jeandat {@literal <caroline.jeandat at rte-france.com>}
 */
@Service
public class LoadflowRestClient {
    static final String LOADFLOW_API_VERSION = "v1";
    private static final String DELIMITER = "/";

    private final RestClient restClient;

    public LoadflowRestClient(
        RestClient.Builder restClientBuilder,
        @Value("${gridsuite.services.loadflow-server.base-uri:http://loadflow-server/}") String loadflowServerBaseUri) {
        this.restClient = restClientBuilder
            .baseUrl(loadflowServerBaseUri + DELIMITER + LOADFLOW_API_VERSION)
            .build();
    }

    public String getParameterProvider(UUID parameterUuid) {
        return restClient.get()
            .uri("/parameters/{parametersUuid}/provider", parameterUuid)
            .retrieve()
            .body(String.class);
    }

    public String getResult(UUID resultUuid, ResultQueryParams queryParams) {
        return restClient.get()
                .uri(uriBuilder -> ResultUriBuilder.build(
                        uriBuilder,
                        "/results/{resultUuid}/limit-violations",
                        resultUuid,
                        null,
                        queryParams,
                        false,
                        false
                ))
            .retrieve()
            .body(String.class);
    }

    public void deleteResult(UUID resultUuid) {
        deleteResults(List.of(resultUuid));
    }

    public void deleteResults(List<UUID> resultUuids) {
        restClient.delete()
            .uri(uriBuilder -> uriBuilder
                .path("/results")
                .queryParam("resultsUuids", resultUuids)
                .build())
            .retrieve()
            .toBodilessEntity();
    }
}
