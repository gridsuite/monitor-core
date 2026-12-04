/**
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.gridsuite.monitor.server.services.useridentity;

import org.gridsuite.monitor.server.clients.UserIdentityRestClient;
import org.gridsuite.monitor.server.dto.useridentity.UserIdentities;
import org.gridsuite.monitor.server.dto.useridentity.UserIdentity;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Service
public class UserIdentityService {

    private final UserIdentityRestClient userIdentityRestClient;

    public UserIdentityService(UserIdentityRestClient userIdentityRestClient) {
        this.userIdentityRestClient = userIdentityRestClient;
    }

    /**
     * Maps each userId to its full name. If an identity is unknown, the userId itself is used.
     */
    public Map<String, String> getFullNames(Collection<String> userIds) {
        List<String> distinctUserIds = new LinkedHashSet<>(userIds).stream().filter(Objects::nonNull).toList();
        UserIdentities userIdentities = userIdentityRestClient.getUserIdentities(distinctUserIds);
        Map<String, String> fullNames = new HashMap<>();
        distinctUserIds.forEach(userId -> fullNames.put(userId, toFullName(userIdentities, userId)));
        return fullNames;
    }

    public String getFullName(String userId) {
        return getFullNames(List.of(userId)).get(userId);
    }

    private String toFullName(UserIdentities userIdentities, String userId) {
        UserIdentity identity = userIdentities != null && userIdentities.data() != null ? userIdentities.data().get(userId) : null;
        return identity == null ? userId : identity.firstName() + " " + identity.lastName();
    }
}
