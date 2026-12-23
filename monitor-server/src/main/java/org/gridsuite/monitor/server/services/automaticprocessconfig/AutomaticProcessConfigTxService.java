/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.gridsuite.monitor.server.services.automaticprocessconfig;

import org.gridsuite.monitor.commons.types.processexecution.ProcessType;
import org.gridsuite.monitor.server.dto.processconfig.AutomaticProcessConfigInfos;
import org.gridsuite.monitor.server.dto.processconfig.AutomaticProcessConfigUpdateRequest;
import org.gridsuite.monitor.server.entities.automaticprocessconfig.AutomaticProcessConfigEntity;
import org.gridsuite.monitor.server.entities.automaticprocessconfig.AutomaticProcessConfigHistoryEntity;
import org.gridsuite.monitor.server.entities.processconfig.AbstractProcessConfigEntity;
import org.gridsuite.monitor.server.error.MonitorServerException;
import org.gridsuite.monitor.server.repositories.automaticprocessconfig.AutomaticProcessConfigHistoryRepository;
import org.gridsuite.monitor.server.repositories.automaticprocessconfig.AutomaticProcessConfigRepository;
import org.gridsuite.monitor.server.repositories.processconfig.ProcessConfigRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.gridsuite.monitor.server.error.MonitorServerBusinessErrorCode.DIFFERENT_PROCESS_CONFIG_TYPE;

/**
 * @author Radouane Khouadri <redouane.khouadri_externe at rte-france.com>
 */
@Service
public class AutomaticProcessConfigTxService {
    private final AutomaticProcessConfigRepository repository;
    private final AutomaticProcessConfigHistoryRepository historyRepository;
    private final ProcessConfigRepository processConfigRepository;

    public AutomaticProcessConfigTxService(
        AutomaticProcessConfigRepository repository,
        AutomaticProcessConfigHistoryRepository historyRepository,
        ProcessConfigRepository processConfigRepository
    ) {
        this.repository = repository;
        this.historyRepository = historyRepository;
        this.processConfigRepository = processConfigRepository;
    }

    @Transactional
    public Optional<UUID> update(AutomaticProcessConfigUpdateRequest request, ProcessType processType, String user) {
        Optional<AbstractProcessConfigEntity> processConfig = processConfigRepository.findById(request.configUuid());
        if (processConfig.isEmpty()) {
            return Optional.empty();
        }

        ProcessType actualType = processConfig.get().getProcessType();
        if (actualType != processType) {
            throw new MonitorServerException(DIFFERENT_PROCESS_CONFIG_TYPE, "Process config type does not match the requested process type",
                Map.of("processConfigType", actualType, "requestedProcessType", processType));
        }

        Optional<AutomaticProcessConfigEntity> existing = repository.findById(processType);
        if (existing.filter(entity -> entity.getProcessConfig().getId().equals(request.configUuid())).isPresent()) {
            return Optional.of(request.configUuid());
        }

        AutomaticProcessConfigEntity entity = existing.orElseGet(AutomaticProcessConfigEntity::new);
        entity.setProcessType(processType);
        entity.setProcessConfig(processConfig.get());
        repository.save(entity);

        AutomaticProcessConfigHistoryEntity history = new AutomaticProcessConfigHistoryEntity();
        history.setProcessType(processType);
        history.setProcessConfig(processConfig.get());
        history.setChangedAt(Instant.now());
        history.setChangedBy(user);
        historyRepository.save(history);
        return Optional.of(request.configUuid());
    }

    @Transactional(readOnly = true)
    public Optional<UUID> get(ProcessType processType) {
        return repository.findById(processType).map(entity -> entity.getProcessConfig().getId());
    }

    @Transactional(readOnly = true)
    public List<AutomaticProcessConfigInfos> getHistory() {
        return historyRepository.findAllByOrderByChangedAtDesc().stream()
            .map(history -> new AutomaticProcessConfigInfos(
                history.getProcessConfig().getId(),
                null,
                history.getProcessType(),
                history.getChangedAt(),
                history.getChangedBy()))
            .toList();
    }

    @Transactional(readOnly = true)
    public List<AutomaticProcessConfigInfos> getActives() {
        return repository.findAll().stream()
            .map(entity -> {
                UUID configUuid = entity.getProcessConfig().getId();
                return historyRepository.findFirstByProcessTypeOrderByChangedAtDesc(entity.getProcessType())
                    .map(history -> new AutomaticProcessConfigInfos(configUuid, null, entity.getProcessType(), history.getChangedAt(), history.getChangedBy()))
                    .orElseGet(() -> new AutomaticProcessConfigInfos(configUuid, null, entity.getProcessType(), null, null));
            })
            .toList();
    }
}
