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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UserIdentityServiceTest {

    @Mock
    private UserIdentityRestClient userIdentityRestClient;

    @InjectMocks
    private UserIdentityService userIdentityService;

    @Test
    void getFullNamesMapsKnownAndFallsBackToUserId() {
        when(userIdentityRestClient.getUserIdentities(List.of("user1", "user2")))
            .thenReturn(new UserIdentities(Map.of("user1", new UserIdentity("titi", "tutu"))));

        Map<String, String> result = userIdentityService.getFullNames(List.of("user1", "user2", "user1"));

        assertThat(result).containsExactlyInAnyOrderEntriesOf(Map.of("user1", "titi tutu", "user2", "user2"));
    }

    @Test
    void getFullNamesHandlesNullResponse() {
        when(userIdentityRestClient.getUserIdentities(List.of("user1"))).thenReturn(null);

        assertThat(userIdentityService.getFullNames(Set.of("user1"))).isEqualTo(Map.of("user1", "user1"));
    }

    @Test
    void getFullNameReturnsFullName() {
        when(userIdentityRestClient.getUserIdentities(List.of("user1")))
            .thenReturn(new UserIdentities(Map.of("user1", new UserIdentity("titi", "tutu"))));

        assertThat(userIdentityService.getFullName("user1")).isEqualTo("titi tutu");
    }
}
