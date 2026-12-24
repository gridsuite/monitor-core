/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.gridsuite.monitor.server.clients;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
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

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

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
                .contentType(MediaType.APPLICATION_JSON)
                .body(toPccMinCsvInfos(csvTranslations))
                .retrieve()
                .body(byte[].class);
    }

    // pcc-min-server expects its own CsvInfos shape ("csvHeaders"/"language"), which differs
    // from the generic CsvExportRequest ("headers"/"enumValueTranslations"/"language"/"oneBusCase")
    // used by the monitor API, so the JSON must be remapped before being forwarded.
    private String toPccMinCsvInfos(String csvTranslations) {
        try {
            JsonNode requestNode = OBJECT_MAPPER.readTree(csvTranslations);
            ObjectNode csvInfosNode = OBJECT_MAPPER.createObjectNode();
            csvInfosNode.set("csvHeaders", requestNode.get("headers"));
            csvInfosNode.set("language", requestNode.get("language"));
            return OBJECT_MAPPER.writeValueAsString(csvInfosNode);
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
}
