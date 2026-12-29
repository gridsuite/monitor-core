/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.gridsuite.monitor.server.services.result.providers;

import org.gridsuite.monitor.commons.types.result.ResultType;
import org.gridsuite.monitor.server.clients.PccMinRestClient;
import org.gridsuite.monitor.server.services.result.ResultProvider;
import org.gridsuite.monitor.server.services.result.ResultQueryParams;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;

/**
 * @author khouloud Kessemtini {@literal <khouloud.kessemtini at rte-france.com>}
 */
@Service
public class PccMinResultProvider implements ResultProvider {
    private final PccMinRestClient pccMinRestClient;

    public PccMinResultProvider(PccMinRestClient pccMinRestClient) {
        this.pccMinRestClient = pccMinRestClient;
    }

    @Override
    public ResultType getType() {
        return ResultType.PCC_MIN;
    }

    @Override
    public String getResult(UUID resultId, ResultQueryParams queryParams) {
        return pccMinRestClient.getResult(resultId, queryParams);
    }

    @Override
    public byte[] exportResult(UUID resultId, ResultQueryParams queryParams, String csvTranslations) {
        return pccMinRestClient.exportResult(resultId, queryParams, csvTranslations);
    }

    @Override
    public void deleteResult(UUID resultId) {
        pccMinRestClient.deleteResult(resultId);
    }

    @Override
    public void deleteResults(List<UUID> resultIds) {
        pccMinRestClient.deleteResults(resultIds);
    }
}
