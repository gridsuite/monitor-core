/**
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.gridsuite.monitor.server.clients;

import org.gridsuite.monitor.commons.types.processconfig.ModificationInfo;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.UUID;

/**
 * @author Franck Lecuyer <franck.lecuyer at rte-france.com>
 */
@Service
public class ExploreRestClient {
    static final String EXPLORE_API_VERSION = "v1";
    private static final String DELIMITER = "/";

    private final RestClient restClient;

    public ExploreRestClient(
        RestClient.Builder restClientBuilder,
        @Value("${gridsuite.services.explore-server.base-uri:http://explore-server/}") String exploreServerBaseUri) {
        this.restClient = restClientBuilder
            .baseUrl(exploreServerBaseUri + DELIMITER + EXPLORE_API_VERSION)
            .build();
    }

    public UUID createStudy(String studyName, UUID caseUuid, UUID loadflowParametersUuid, UUID parentFolderId,
                            List<ModificationInfo> modificationInfos) {
        return restClient.post()
            .uri(uriBuilder -> uriBuilder
                .path("/explore/studies")
                .queryParam("studyName", studyName)
                .queryParam("caseUuid", caseUuid)
                .queryParam("loadflowParametersUuid", loadflowParametersUuid)
                .queryParam("parentDirectoryUuid", parentFolderId)
                .build())
            .body(modificationInfos)
            .retrieve()
            .body(UUID.class);
    }
}
