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

import java.util.UUID;

/**
 * @author khouloud Kessemtini {@literal <khouloud.kessemtini at rte-france.com>}
 */
@Service
public class PccMinRestClient {
    static final String PCC_MIN_API_VERSION = "v1";
    private static final String DELIMITER = "/";

    private final RestClient restClient;

    public PccMinRestClient(
        RestClient.Builder restClientBuilder,
        @Value("${gridsuite.services.pccmin-server.base-uri:http://pcc-min-server/}") String pccMinServerBaseUri) {
        this.restClient = restClientBuilder
            .baseUrl(pccMinServerBaseUri + DELIMITER + PCC_MIN_API_VERSION)
            .build();
    }

    public String getResult(UUID resultUuid, ResultQueryParams queryParams) {
        return restClient.get()
                .uri(uriBuilder -> ResultUriBuilder.build(
                        uriBuilder,
                        "/results/{resultUuid}",
                        resultUuid,
                        null,
                        queryParams,
                        false,
                        true
                ))
                .retrieve()
                .body(String.class);
    }

    public byte[] exportResult(UUID resultUuid, ResultQueryParams queryParams, String csvTranslations) {
        return restClient.post()
                .uri(uriBuilder -> ResultUriBuilder.build(
                        uriBuilder,
                        "/results/{resultUuid}/csv",
                        resultUuid,
                        null,
                        queryParams,
                        false,
                        false
                ))
                .body(csvTranslations)
                .retrieve()
                .body(byte[].class);
    }

    public void deleteResult(UUID resultUuid) {
        restClient.delete()
            .uri(uriBuilder -> uriBuilder
                .path("/results")
                .queryParam("resultsUuids", resultUuid)
                .build())
            .retrieve()
            .toBodilessEntity();
    }
}
