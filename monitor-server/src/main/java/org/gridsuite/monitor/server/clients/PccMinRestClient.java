/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.gridsuite.monitor.server.clients;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.gridsuite.monitor.server.dto.processexecution.CsvExportRequest;
import org.gridsuite.monitor.server.services.result.ResultQueryParams;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.UUID;

/**
 * @author khouloud Kessemtini {@literal <khouloud.kessemtini at rte-france.com>}
 */
@Service
public class PccMinRestClient {
    static final String PCC_MIN_API_VERSION = "v1";
    private static final String DELIMITER = "/";

    private final ObjectMapper objectMapper;
    private final RestClient restClient;

    public PccMinRestClient(
            ObjectMapper objectMapper, RestClient.Builder restClientBuilder,
            @Value("${gridsuite.services.pccmin-server.base-uri:http://pcc-min-server/}") String pccMinServerBaseUri) {
        this.objectMapper = objectMapper;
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
                .contentType(MediaType.APPLICATION_JSON)
                .body(toPccMinCsvInfos(csvTranslations))
                .retrieve()
                .body(byte[].class);
    }

    private PccMinCsvInfos toPccMinCsvInfos(String csvTranslations) {
        try {
            CsvExportRequest request = objectMapper.readValue(csvTranslations, CsvExportRequest.class);
            return new PccMinCsvInfos(request.headers(), request.language());
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Invalid CSV export request: " + csvTranslations, e);
        }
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

    private record PccMinCsvInfos(
        List<String> csvHeaders,
        String language
    ) { }
}
