/**
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.gridsuite.monitor.server.clients;

import org.gridsuite.monitor.commons.types.processconfig.ModificationInfo;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.client.RestClientTest;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.match.MockRestRequestMatchers;
import org.springframework.test.web.client.response.MockRestResponseCreators;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.AssertionsForClassTypes.assertThat;

@RestClientTest(ExploreRestClient.class)
@ContextConfiguration(classes = { ExploreRestClient.class })
class ExploreRestClientTest {

    @Autowired
    private ExploreRestClient exploreRestClient;

    @Autowired
    private MockRestServiceServer server;

    @AfterEach
    void tearDown() {
        server.verify();
    }

    @Test
    void createStudy() {
        UUID caseUuid = UUID.randomUUID();
        UUID loadflowParametersUuid = UUID.randomUUID();
        UUID parentDirectoryUuid = UUID.randomUUID();
        UUID modificationUuid = UUID.randomUUID();
        UUID studyUuid = UUID.randomUUID();
        List<ModificationInfo> modifications = List.of(new ModificationInfo(modificationUuid, "modification", true));

        server.expect(MockRestRequestMatchers.method(HttpMethod.POST))
            .andExpect(MockRestRequestMatchers.requestTo("http://explore-server/v1/explore/studies?studyName=study&caseUuid=" + caseUuid
                + "&loadflowParametersUuid=" + loadflowParametersUuid + "&parentDirectoryUuid=" + parentDirectoryUuid))
            .andExpect(MockRestRequestMatchers.content().json("[{\"modificationUuid\":\"" + modificationUuid
                + "\",\"description\":\"modification\",\"active\":true}]"))
            .andRespond(MockRestResponseCreators.withSuccess("\"" + studyUuid + "\"", MediaType.APPLICATION_JSON));

        UUID result = exploreRestClient.createStudy("study", caseUuid, loadflowParametersUuid, parentDirectoryUuid, modifications);

        assertThat(result).isEqualTo(studyUuid);
    }
}
