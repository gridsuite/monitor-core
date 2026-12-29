/**
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.gridsuite.monitor.server.services.processexecution;

import org.gridsuite.monitor.commons.types.messaging.ProcessExecutionStatusUpdate;
import org.gridsuite.monitor.commons.types.messaging.ProcessExecutionStep;
import org.gridsuite.monitor.commons.types.processexecution.*;
import org.gridsuite.monitor.commons.types.result.ResultInfos;
import org.gridsuite.monitor.server.dto.processconfig.PersistedProcessConfig;
import org.gridsuite.monitor.server.entities.processexecution.ProcessExecutionEntity;
import org.gridsuite.monitor.server.entities.processexecution.ProcessExecutionStepEntity;
import org.gridsuite.monitor.server.error.MonitorServerBusinessErrorCode;
import org.gridsuite.monitor.server.error.MonitorServerException;
import org.gridsuite.monitor.server.mappers.processexecution.ProcessExecutionMapper;
import org.gridsuite.monitor.server.mappers.processexecution.ProcessExecutionStepMapper;
import org.gridsuite.monitor.server.repositories.ProcessExecutionRepository;
import org.gridsuite.monitor.server.services.processconfig.ProcessConfigService;
import org.gridsuite.monitor.server.utils.S3PathResolver;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;

@Service
@Transactional(readOnly = true)
public class ProcessExecutionTxService {

    private static final Logger LOGGER = LoggerFactory.getLogger(ProcessExecutionTxService.class);

    private final ProcessExecutionRepository processExecutionRepository;
    private final ProcessExecutionStepMapper processExecutionStepMapper;
    private final ProcessExecutionMapper processExecutionMapper;
    private final ProcessConfigService processConfigService;
    private final S3PathResolver s3PathResolver;

    public ProcessExecutionTxService(ProcessExecutionRepository processExecutionRepository,
                                     ProcessExecutionStepMapper processExecutionStepMapper,
                                     ProcessExecutionMapper processExecutionMapper,
                                     ProcessConfigService processConfigService,
                                     S3PathResolver s3PathResolver) {
        this.processExecutionRepository = processExecutionRepository;
        this.processExecutionStepMapper = processExecutionStepMapper;
        this.processExecutionMapper = processExecutionMapper;
        this.processConfigService = processConfigService;
        this.s3PathResolver = s3PathResolver;
    }

    @Transactional
    public Optional<ProcessCreationResult> createExecution(
        UUID caseUuid,
        String caseName,
        String userId,
        UUID processConfigId,
        UUID executionId,
        UUID reportId,
        boolean isDebug,
        ProcessExecutionTriggerType triggerType
    ) {
        Optional<PersistedProcessConfig> persistedProcessConfigOpt = processConfigService.getProcessConfig(processConfigId);
        if (persistedProcessConfigOpt.isPresent()) {
            PersistedProcessConfig persistedProcessConfig = persistedProcessConfigOpt.get();

            String debugFileLocation = isDebug
                ? s3PathResolver.toDebugLocation(persistedProcessConfig.processConfig().processType(), executionId)
                : null;

            processExecutionRepository.save(ProcessExecutionEntity.builder()
                .id(executionId)
                .type(persistedProcessConfig.processConfig().processType())
                .caseUuid(caseUuid)
                .caseName(caseName)
                .processConfigId(persistedProcessConfig.id())
                .status(ProcessStatus.SCHEDULED)
                .triggerType(triggerType)
                .scheduledAt(Instant.now())
                .reportId(reportId)
                .userId(userId)
                .debugFileLocation(debugFileLocation)
                .build());

            return Optional.of(new ProcessCreationResult(
                debugFileLocation,
                persistedProcessConfig.processConfig()
            ));
        }
        return Optional.empty();
    }

    /**
     * @return true if the update was applied, false if it was rejected (forbidden transition) or the execution was not found
     */
    @Transactional
    public boolean updateExecution(UUID executionId, ProcessExecutionStatusUpdate payload) {
        return processExecutionRepository.findById(executionId).map(execution -> {
            if (!isStatusUpdateAllowed(execution, payload.getStatus())) {
                LOGGER.error("Forbidden status transition for execution {}: {} -> {}, update ignored", execution.getId(), execution.getStatus(), payload.getStatus());
                return false;
            }
            clearStepsForRetry(execution, payload.getStatus());
            execution.setStatus(payload.getStatus());
            if (payload.getExecutionEnvName() != null) {
                execution.setExecutionEnvName(payload.getExecutionEnvName());
            }
            if (payload.getStartedAt() != null) {
                execution.setStartedAt(payload.getStartedAt());
            }
            if (payload.getCompletedAt() != null) {
                execution.setCompletedAt(payload.getCompletedAt());
            }
            processExecutionRepository.save(execution);
            return true;
        }).orElseGet(() -> {
            LOGGER.warn("Execution {} not found in DB, ignoring status update", executionId);
            return false;
        });
    }

    private void clearStepsForRetry(ProcessExecutionEntity execution, ProcessStatus requestedStatus) {
        if (execution.getStatus() == ProcessStatus.RUNNING && requestedStatus == ProcessStatus.RUNNING) {
            int stepCount = execution.getSteps() != null ? execution.getSteps().size() : 0;
            LOGGER.info("Execution {} is being retried; clearing {} steps and failure message from the previous attempt",
                    execution.getId(), stepCount);
            Optional.ofNullable(execution.getSteps()).ifPresent(List::clear);
            execution.setFailureMessage(null);
        }
    }

    /**
     * @return true if the update was applied, false if it was rejected (forbidden transition) or the execution was not found
     */
    @Transactional
    public void updateExecutionStatus(UUID executionId, ProcessStatus status) {
        processExecutionRepository.findById(executionId).ifPresentOrElse(execution -> {
            if (!isStatusUpdateAllowed(execution, status)) {
                LOGGER.error("Forbidden status transition for execution {}: {} -> {}, update ignored", execution.getId(), execution.getStatus(), status);
                return;
            }
            execution.setStatus(status);
            processExecutionRepository.save(execution);
        }, () -> LOGGER.warn("Execution {} not found in DB, ignoring status update", executionId));
    }

    private boolean isStatusUpdateAllowed(ProcessExecutionEntity execution, ProcessStatus requested) {
        ProcessStatus current = execution.getStatus();
        return current == null || current.canTransitionTo(requested);
    }

    @Transactional
    public void failExecutionFromDeadLetter(UUID executionId, String failureMessage) {
        processExecutionRepository.findById(executionId).ifPresentOrElse(execution -> markExecutionFailed(execution, failureMessage),
            () -> LOGGER.warn("Execution {} not found in DB, ignoring dead-letter message", executionId));
    }

    private void markExecutionFailed(ProcessExecutionEntity execution, String failureMessage) {
        if (execution.getStatus() != null && execution.getStatus().isTerminal()) {
            // A dead-letter message must not overwrite an execution in terminal state
            // This can happen if an execution throws an exception that is then forwarded to the dead-letter queue,
            // but the execution was already marked as FAILED or CANCELED by the worker
            return;
        }

        Instant failedAt = Instant.now();
        execution.setStatus(ProcessStatus.FAILED);
        execution.setFailureMessage(failureMessage);
        execution.setCompletedAt(failedAt);
        Optional.ofNullable(execution.getSteps()).orElse(List.of()).forEach(step -> {
            if (step.getStatus() == StepStatus.RUNNING) {
                step.setStatus(StepStatus.FAILED);
                step.setCompletedAt(failedAt);
            } else if (step.getStatus() == StepStatus.SCHEDULED) {
                step.setStatus(StepStatus.SKIPPED);
                step.setStartedAt(failedAt);
                step.setCompletedAt(failedAt);
            }
        });
        processExecutionRepository.save(execution);
    }

    @Transactional
    public void updateStepStatus(UUID executionId, ProcessExecutionStep processExecutionStep) {
        processExecutionRepository.findById(executionId).ifPresentOrElse(execution -> {
            ProcessExecutionStepEntity stepEntity = processExecutionStepMapper.toEntity(processExecutionStep);
            updateStep(execution, stepEntity);
            processExecutionRepository.save(execution);
        }, () -> LOGGER.warn("Execution {} not found in DB, ignoring step update", executionId));
    }

    @Transactional
    public void updateStepsStatuses(UUID executionId, List<ProcessExecutionStep> processExecutionSteps) {
        processExecutionRepository.findById(executionId).ifPresentOrElse(execution -> {
            processExecutionSteps.forEach(processExecutionStep -> {
                ProcessExecutionStepEntity stepEntity = processExecutionStepMapper.toEntity(processExecutionStep);
                updateStep(execution, stepEntity);
            });
            processExecutionRepository.save(execution);
        }, () -> LOGGER.warn("Execution {} not found in DB, ignoring steps update", executionId));
    }

    public Optional<UUID> getReportId(UUID executionId) {
        return processExecutionRepository.findById(executionId)
            .map(ProcessExecutionEntity::getReportId);
    }

    public Optional<List<ResultInfos>> getResultInfos(UUID executionId) {
        return processExecutionRepository.findById(executionId)
            .map(execution -> Optional.ofNullable(execution.getSteps()).orElse(List.of()).stream()
                .filter(step -> step.getResultId() != null)
                .map(step -> new ResultInfos(step.getResultId(), step.getResultType()))
                .toList());
    }

    public Optional<String> getDebugFileLocation(UUID executionId) {
        return processExecutionRepository.findById(executionId)
            .map(ProcessExecutionEntity::getDebugFileLocation);
    }

    public List<ProcessExecution> getProcessExecutions() {
        return processExecutionRepository.findAllByScheduledAtIsNotNullOrderByScheduledAtDesc().stream()
            .map(processExecutionMapper::toDto)
            .toList();
    }

    public List<ProcessExecution> getAutomaticProcessExecutions() {
        List<ProcessExecutionEntity> processExecutions = new ArrayList<>();

        for (ProcessType processType : ProcessType.values()) {
            List<ProcessExecutionEntity> lastThreeCompletedProcessExecutionsOrdered =
                    processExecutionRepository.findTop3ByTypeAndTriggerTypeAndStatusOrderByScheduledAtDesc(processType, ProcessExecutionTriggerType.AUTO, ProcessStatus.COMPLETED);

            processExecutions.addAll(lastThreeCompletedProcessExecutionsOrdered);

            Optional<ProcessExecutionEntity> lastFailedProcessExecution =
                    processExecutionRepository.findFirstByTypeAndTriggerTypeAndStatusOrderByScheduledAtDesc(processType, ProcessExecutionTriggerType.AUTO, ProcessStatus.FAILED);
            if (!lastThreeCompletedProcessExecutionsOrdered.isEmpty()) {
                lastFailedProcessExecution = lastFailedProcessExecution
                        .filter(failed ->
                                failed.getScheduledAt().isAfter(lastThreeCompletedProcessExecutionsOrdered.getLast().getScheduledAt()));
            }

            lastFailedProcessExecution.ifPresent(processExecutions::add);
        }

        return processExecutions.stream()
                .sorted(Comparator
                        .comparing((ProcessExecutionEntity execution) -> execution.getType().name())
                        .thenComparing(ProcessExecutionEntity::getScheduledAt, Comparator.reverseOrder()))
                .map(processExecutionMapper::toDto)
                .toList();
    }

    public Optional<ProcessExecution> getExecution(UUID executionId) {
        return processExecutionRepository.findById(executionId)
            .map(processExecutionMapper::toDto);
    }

    @Transactional
    public Optional<ProcessExecution> updateExecutionRetained(UUID executionId, boolean retained) {
        return processExecutionRepository.findById(executionId).map(execution -> {
            execution.setRetained(retained);
            return processExecutionMapper.toDto(processExecutionRepository.save(execution));
        });
    }

    public Optional<List<ProcessExecutionStep>> getStepsInfos(UUID executionId) {
        return processExecutionRepository.findById(executionId)
            .map(execution -> Optional.ofNullable(execution.getSteps()).orElse(List.of()).stream()
                .map(processExecutionStepMapper::toDto)
                .toList());
    }

    @Transactional
    public Optional<ProcessDeletionInfos> deleteExecution(UUID executionId) {
        Optional<ProcessExecutionEntity> opt =
            processExecutionRepository.findById(executionId);
        if (opt.isEmpty()) {
            return Optional.empty();
        }

        ProcessExecutionEntity entity = opt.get();
        if (entity.isRetained()) {
            throw new MonitorServerException(MonitorServerBusinessErrorCode.EXECUTION_RETAINED, "This execution is protected from deletion.");
        }
        ProcessDeletionInfos infos = ProcessDeletionInfos.fromProcessExecutionEntity(entity);

        processExecutionRepository.delete(entity);

        return Optional.of(infos);
    }

    @Transactional
    public List<ProcessDeletionInfos> deleteExpiredExecutions(Instant deleteBeforeDate) {
        List<ProcessExecutionEntity> expiredExecutions =
            processExecutionRepository.findAllByScheduledAtBeforeAndRetainedFalse(deleteBeforeDate).stream()
                .filter(execution -> execution.getStatus() != null && execution.getStatus().isTerminal())
                .toList();
        List<ProcessDeletionInfos> infos = expiredExecutions.stream()
            .map(ProcessDeletionInfos::fromProcessExecutionEntity)
            .toList();
        processExecutionRepository.deleteAll(expiredExecutions);
        return infos;
    }

    @Transactional
    public void clearResourceReferences(UUID executionId) {
        processExecutionRepository.findById(executionId).ifPresent(execution -> {
            execution.setReportId(null);
            execution.setDebugFileLocation(null);
            processExecutionRepository.save(execution);
        });
    }

    public Optional<ProcessDeletionInfos> getProcessDeletionInfos(UUID executionId) {
        Optional<ProcessExecutionEntity> opt =
            processExecutionRepository.findById(executionId);
        return opt.map(ProcessDeletionInfos::fromProcessExecutionEntity);
    }

    private void updateStep(ProcessExecutionEntity execution, ProcessExecutionStepEntity stepEntity) {
        List<ProcessExecutionStepEntity> steps = Optional.ofNullable(execution.getSteps()).orElseGet(() -> {
            List<ProcessExecutionStepEntity> newSteps = new ArrayList<>();
            execution.setSteps(newSteps);
            return newSteps;
        });
        steps.stream()
            .filter(s -> s.getId().equals(stepEntity.getId()))
            .findFirst()
            .ifPresentOrElse(
                existingStep -> {
                    if (isStatusUpdateAllowed(existingStep, stepEntity.getStatus())) {
                        processExecutionStepMapper.updateEntityFromEntity(stepEntity, existingStep);
                    } else {
                        LOGGER.error("Forbidden status transition for step {}: {} -> {}, update ignored", existingStep.getId(), existingStep.getStatus(), stepEntity.getStatus());
                    }
                },
                () -> steps.add(stepEntity));
    }

    private boolean isStatusUpdateAllowed(ProcessExecutionStepEntity existingStep, StepStatus requested) {
        StepStatus current = existingStep.getStatus();
        return current == null || current.canTransitionTo(requested);
    }

    @Transactional
    public Optional<UUID> deleteExecutionSteps(UUID executionId) {
        Optional<ProcessExecutionEntity> executionOpt =
                processExecutionRepository.findById(executionId);

        if (executionOpt.isEmpty()) {
            return Optional.empty();
        }
        ProcessExecutionEntity execution = executionOpt.get();
        execution.getSteps().clear();
        processExecutionRepository.save(execution);
        return Optional.of(executionId);
    }
}
