/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.gridsuite.monitor.server.services.automaticprocessconfig;

import org.gridsuite.monitor.commons.types.processexecution.ProcessType;
import org.gridsuite.monitor.server.clients.DirectoryRestClient;
import org.gridsuite.monitor.server.dto.processconfig.AutomaticProcessConfigInfos;
import org.gridsuite.monitor.server.dto.processconfig.AutomaticProcessConfigUpdateRequest;
import org.gridsuite.monitor.server.messaging.FrontendNotificationService;
import org.gridsuite.monitor.server.services.useridentity.UserIdentityService;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.stream.Collectors;

/**
 * @author Antoine Bouhours <antoine.bouhours at rte-france.com>
 */
@Service
public class AutomaticProcessConfigService {
    private final AutomaticProcessConfigTxService automaticProcessConfigTxService;
    private final DirectoryRestClient directoryRestClient;
    private final FrontendNotificationService frontendNotificationService;
    private final UserIdentityService userIdentityService;

    public AutomaticProcessConfigService(AutomaticProcessConfigTxService automaticProcessConfigTxService,
                                         DirectoryRestClient directoryRestClient,
                                         FrontendNotificationService frontendNotificationService,
                                         UserIdentityService userIdentityService) {
        this.automaticProcessConfigTxService = automaticProcessConfigTxService;
        this.directoryRestClient = directoryRestClient;
        this.frontendNotificationService = frontendNotificationService;
        this.userIdentityService = userIdentityService;
    }

    public Optional<UUID> update(AutomaticProcessConfigUpdateRequest request, ProcessType processType, String user) {
        Optional<UUID> result = automaticProcessConfigTxService.update(request, processType, user);
        if (result.isPresent()) {
            frontendNotificationService.sendAutomaticProcessConfigUpdateMessage();
        }
        return result;
    }

    public Optional<UUID> get(ProcessType processType) {
        return automaticProcessConfigTxService.get(processType);
    }

    public List<AutomaticProcessConfigInfos> getHistory() {
        return withResolvedNames(automaticProcessConfigTxService.getHistory());
    }

    public List<AutomaticProcessConfigInfos> getActives() {
        return withResolvedNames(automaticProcessConfigTxService.getActives());
    }

    private List<AutomaticProcessConfigInfos> withResolvedNames(List<AutomaticProcessConfigInfos> infos) {
        if (infos.isEmpty()) {
            return infos;
        }

        return withChangedByFullNames(withProcessConfigNames(infos));
    }

    private List<AutomaticProcessConfigInfos> withProcessConfigNames(List<AutomaticProcessConfigInfos> infos) {
        List<UUID> processConfigUuids = infos.stream().map(AutomaticProcessConfigInfos::processConfigUuid).distinct().toList();

        Map<UUID, String> processConfigNames = Objects.requireNonNullElse(directoryRestClient.getElementNames(processConfigUuids), Collections.emptyMap());

        return infos.stream().map(info -> info.withProcessConfigName(processConfigNames.get(info.processConfigUuid()))).toList();
    }

    private List<AutomaticProcessConfigInfos> withChangedByFullNames(List<AutomaticProcessConfigInfos> infos) {
        Set<String> userIds = infos.stream().map(AutomaticProcessConfigInfos::changedBy).filter(Objects::nonNull).collect(Collectors.toSet());
        Map<String, String> userFullNames = userIdentityService.getFullNames(userIds);

        return infos.stream().map(info -> {
            String userId = info.changedBy();
            if (userId == null) {
                return info;
            }

            return info.withChangedBy(userFullNames.getOrDefault(userId, userId));
        }).toList();
    }
}
