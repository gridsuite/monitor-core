/**
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.gridsuite.monitor.server.services.processexecution;

import org.gridsuite.monitor.commons.types.messaging.ProcessExecutionStatusUpdate;
import org.gridsuite.monitor.commons.types.messaging.ProcessExecutionStep;
import org.gridsuite.monitor.commons.types.processconfig.ModificationInfo;
import org.gridsuite.monitor.commons.types.processconfig.SecurityAnalysisConfig;
import org.gridsuite.monitor.commons.types.processexecution.ProcessExecution;
import org.gridsuite.monitor.commons.types.processexecution.ProcessExecutionTriggerType;
import org.gridsuite.monitor.commons.types.processexecution.ProcessStatus;
import org.gridsuite.monitor.commons.types.processexecution.ProcessType;
import org.gridsuite.monitor.commons.types.processexecution.StepStatus;
import org.gridsuite.monitor.commons.types.result.ResultInfos;
import org.gridsuite.monitor.commons.types.result.ResultType;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mapstruct.factory.Mappers;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * @author Antoine Bouhours <antoine.bouhours at rte-france.com>
 */
@ExtendWith({MockitoExtension.class})
class ProcessExecutionTxServiceTest {
    @Mock
    private ProcessExecutionRepository executionRepository;

    @Mock
    private ProcessConfigService processConfigService;

    @Mock
    private S3PathResolver s3PathResolver;

    @Spy
    private ProcessExecutionStepMapper processExecutionStepMapper = Mappers.getMapper(ProcessExecutionStepMapper.class);

    @Spy
    private ProcessExecutionMapper processExecutionMapper = Mappers.getMapper(ProcessExecutionMapper.class);

    @InjectMocks
    private ProcessExecutionTxService processExecutionTxService;

    private SecurityAnalysisConfig securityAnalysisConfig;
    private UUID caseUuid;
    private String caseName;
    private UUID executionId;
    private UUID reportId;
    private String debugFileLocation;
    private String userId;

    @BeforeEach
    void setUp() {
        caseUuid = UUID.randomUUID();
        caseName = "case";
        executionId = UUID.randomUUID();
        reportId = UUID.randomUUID();
        debugFileLocation = "debug/file/location";
        userId = "user1";
        securityAnalysisConfig = new SecurityAnalysisConfig(
                UUID.randomUUID(),
                List.of(new ModificationInfo(UUID.randomUUID(), "descr", true)),
                UUID.randomUUID()
        );
    }

    @Test
    void createExecutionPersistsTriggerType() {
        when(s3PathResolver.toDebugLocation(eq(ProcessType.SECURITY_ANALYSIS.name()), any(UUID.class))).thenReturn(debugFileLocation);
        when(processConfigService.getProcessConfig(any(UUID.class))).thenReturn(Optional.of(new PersistedProcessConfig(UUID.randomUUID(), securityAnalysisConfig)));

        Optional<ProcessCreationResult> result = processExecutionTxService.createExecution(
            caseUuid, caseName, userId, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), true, ProcessExecutionTriggerType.AUTO
        );

        assertThat(result).isNotEmpty();
        verify(processConfigService).getProcessConfig(any(UUID.class));
        verify(executionRepository).save(argThat(execution ->
                        execution.getId() != null &&
                        ProcessType.SECURITY_ANALYSIS.name().equals(execution.getType()) &&
                        caseUuid.equals(execution.getCaseUuid()) &&
                        caseName.equals(execution.getCaseName()) &&
                        userId.equals(execution.getUserId()) &&
                        ProcessExecutionTriggerType.AUTO.equals(execution.getTriggerType()) &&
                        ProcessStatus.SCHEDULED.equals(execution.getStatus()) &&
                        execution.getScheduledAt() != null &&
                        execution.getStartedAt() == null
        ));
        verify(s3PathResolver).toDebugLocation(eq(ProcessType.SECURITY_ANALYSIS.name()), any(UUID.class));
    }

    @Test
    void updateExecutionShouldClearStepsAndFailureMessageOnRunningToRunningRetry() {
        ProcessExecutionStepEntity step = ProcessExecutionStepEntity.builder()
                .id(UUID.randomUUID())
                .stepType("STEP_1")
                .status(StepStatus.RUNNING)
                .build();
        ProcessExecutionEntity execution = ProcessExecutionEntity.builder()
                .id(executionId)
                .status(ProcessStatus.RUNNING)
                .failureMessage("previous failure")
                .steps(new ArrayList<>(List.of(step)))
                .build();
        when(executionRepository.findById(executionId)).thenReturn(Optional.of(execution));

        boolean applied = processExecutionTxService.updateExecution(executionId,
                new ProcessExecutionStatusUpdate(ProcessStatus.RUNNING, "env", Instant.now(), null));

        assertThat(applied).isTrue();
        assertThat(execution.getSteps()).isEmpty();
        assertThat(execution.getFailureMessage()).isNull();
    }

    @Test
    void updateExecutionShouldNotClearStepsOnNonRetryTransition() {
        ProcessExecutionStepEntity step = ProcessExecutionStepEntity.builder()
                .id(UUID.randomUUID())
                .stepType("STEP_1")
                .status(StepStatus.RUNNING)
                .build();
        ProcessExecutionEntity execution = ProcessExecutionEntity.builder()
                .id(executionId)
                .status(ProcessStatus.RUNNING)
                .steps(new ArrayList<>(List.of(step)))
                .build();
        when(executionRepository.findById(executionId)).thenReturn(Optional.of(execution));

        boolean applied = processExecutionTxService.updateExecution(executionId,
                new ProcessExecutionStatusUpdate(ProcessStatus.COMPLETED, "env", null, Instant.now()));

        assertThat(applied).isTrue();
        assertThat(execution.getSteps()).hasSize(1);
    }

    @Test
    void updateExecutionStatusShouldUpdateStatusOnly() {
        ProcessExecutionEntity execution = ProcessExecutionEntity.builder()
                .id(executionId)
                .type(ProcessType.SECURITY_ANALYSIS.name())
                .caseUuid(caseUuid)
                .reportId(reportId)
                .userId(userId)
                .status(ProcessStatus.SCHEDULED)
                .scheduledAt(Instant.now())
                .build();
        when(executionRepository.findById(executionId)).thenReturn(Optional.of(execution));

        boolean applied = processExecutionTxService.updateExecution(executionId, new ProcessExecutionStatusUpdate(ProcessStatus.RUNNING, null, null, null));

        assertThat(applied).isTrue();
        verify(executionRepository).findById(executionId);
        assertThat(execution.getStatus()).isEqualTo(ProcessStatus.RUNNING);
        assertThat(execution.getExecutionEnvName()).isNull();
        assertThat(execution.getStartedAt()).isNull();
        assertThat(execution.getCompletedAt()).isNull();
        assertThat(execution.getReportId()).isEqualTo(reportId);
        verify(executionRepository).save(execution);
    }

    @Test
    void updateExecutionStatusShouldUpdateAllFields() {
        ProcessExecutionEntity execution = ProcessExecutionEntity.builder()
                .id(executionId)
                .type(ProcessType.SECURITY_ANALYSIS.name())
                .caseUuid(caseUuid)
                .reportId(reportId)
                .userId(userId)
                .status(ProcessStatus.RUNNING)
                .scheduledAt(Instant.now())
                .build();
        when(executionRepository.findById(executionId)).thenReturn(Optional.of(execution));
        String envName = "production-env";
        Instant startedAt = Instant.now().minusSeconds(60);
        Instant completedAt = Instant.now();

        boolean wasExecutionUpdated = processExecutionTxService.updateExecution(executionId, new ProcessExecutionStatusUpdate(ProcessStatus.COMPLETED, envName, startedAt, completedAt));

        assertThat(wasExecutionUpdated).isTrue();
        verify(executionRepository).findById(executionId);
        assertThat(execution.getStatus()).isEqualTo(ProcessStatus.COMPLETED);
        assertThat(execution.getExecutionEnvName()).isEqualTo(envName);
        assertThat(execution.getStartedAt()).isEqualTo(startedAt);
        assertThat(execution.getCompletedAt()).isEqualTo(completedAt);
        assertThat(execution.getReportId()).isEqualTo(reportId);
        verify(executionRepository).save(execution);
    }

    @Test
    void updateExecutionStatusShouldHandleExecutionNotFound() {
        when(executionRepository.findById(executionId)).thenReturn(Optional.empty());

        boolean wasExecutionUpdated = processExecutionTxService.updateExecution(executionId, new ProcessExecutionStatusUpdate(ProcessStatus.COMPLETED, "env", Instant.now(), Instant.now()));

        assertThat(wasExecutionUpdated).isFalse();
        verify(executionRepository).findById(executionId);
        verify(executionRepository, never()).save(any());
    }

    @Test
    void updateExecutionStatusByStatusShouldHandleExecutionNotFound() {
        when(executionRepository.findById(executionId)).thenReturn(Optional.empty());

        processExecutionTxService.updateExecutionStatus(executionId, ProcessStatus.CANCELING);

        verify(executionRepository, never()).save(any());
    }

    @Test
    void updateExecutionShouldAllowSameStatusEvenWhenFinal() {
        ProcessExecutionEntity execution = ProcessExecutionEntity.builder()
            .id(executionId)
            .status(ProcessStatus.COMPLETED)
            .build();

        when(executionRepository.findById(executionId))
            .thenReturn(Optional.of(execution));

        boolean applied = processExecutionTxService.updateExecution(
            executionId,
            new ProcessExecutionStatusUpdate(ProcessStatus.COMPLETED, "other-env", null, null)
        );

        assertThat(applied).isTrue();
        assertThat(execution.getExecutionEnvName()).isEqualTo("other-env");
        verify(executionRepository).save(execution);
    }

    @Test
    void updateExecutionShouldRejectTransitionFromFinalStatus() {
        ProcessExecutionEntity execution = ProcessExecutionEntity.builder()
            .id(executionId)
            .status(ProcessStatus.COMPLETED)
            .build();

        when(executionRepository.findById(executionId))
            .thenReturn(Optional.of(execution));

        boolean applied = processExecutionTxService.updateExecution(
            executionId,
            new ProcessExecutionStatusUpdate(ProcessStatus.RUNNING, "other-env", null, null)
        );

        assertThat(applied).isFalse();
        assertThat(execution.getStatus()).isEqualTo(ProcessStatus.COMPLETED);
        assertThat(execution.getExecutionEnvName()).isNull();
        verify(executionRepository, never()).save(any());
    }

    @Test
    void updateExecutionStatusShouldAllowSameStatus() {
        ProcessExecutionEntity execution = ProcessExecutionEntity.builder()
            .id(executionId)
            .status(ProcessStatus.COMPLETED)
            .build();

        when(executionRepository.findById(executionId))
            .thenReturn(Optional.of(execution));

        processExecutionTxService.updateExecutionStatus(executionId, ProcessStatus.COMPLETED);

        assertThat(execution.getStatus()).isEqualTo(ProcessStatus.COMPLETED);
        verify(executionRepository).save(execution);
    }

    @Test
    void updateExecutionStatusShouldRejectTransitionFromFinalStatus() {
        ProcessExecutionEntity execution = ProcessExecutionEntity.builder()
            .id(executionId)
            .status(ProcessStatus.COMPLETED)
            .build();

        when(executionRepository.findById(executionId))
            .thenReturn(Optional.of(execution));

        processExecutionTxService.updateExecutionStatus(executionId, ProcessStatus.RUNNING);

        assertThat(execution.getStatus()).isEqualTo(ProcessStatus.COMPLETED);
        verify(executionRepository, never()).save(any());
    }

    @Test
    void updateExecutionShouldRejectForbiddenStatusUpdate() {
        ProcessExecutionEntity execution = ProcessExecutionEntity.builder()
            .id(executionId)
            .status(ProcessStatus.SCHEDULED)
            .build();
        when(executionRepository.findById(executionId)).thenReturn(Optional.of(execution));

        boolean applied = processExecutionTxService.updateExecution(executionId,
            new ProcessExecutionStatusUpdate(ProcessStatus.COMPLETED, null, null, Instant.now()));
        assertThat(applied).isFalse();
        verify(executionRepository, never()).save(any());
    }

    @Test
    void updateExecutionStatusShouldNotRejectSameStatusUpdate() {
        ProcessExecutionEntity execution = ProcessExecutionEntity.builder()
            .id(executionId)
            .status(ProcessStatus.CANCELING)
            .build();
        when(executionRepository.findById(executionId)).thenReturn(Optional.of(execution));

        processExecutionTxService.updateExecutionStatus(executionId, ProcessStatus.CANCELING);

        assertThat(execution.getStatus()).isEqualTo(ProcessStatus.CANCELING);
        verify(executionRepository).save(execution);
    }

    @Test
    void updateExecutionStatusShouldAllowRunningToCanceling() {
        ProcessExecutionEntity execution = ProcessExecutionEntity.builder()
            .id(executionId)
            .status(ProcessStatus.RUNNING)
            .build();
        when(executionRepository.findById(executionId)).thenReturn(Optional.of(execution));

        processExecutionTxService.updateExecutionStatus(executionId, ProcessStatus.CANCELING);

        assertThat(execution.getStatus()).isEqualTo(ProcessStatus.CANCELING);
        verify(executionRepository).save(execution);
    }

    @Test
    void updateExecutionStatusShouldUpdateStatus() {
        ProcessExecutionEntity execution = ProcessExecutionEntity.builder()
            .id(executionId)
            .status(ProcessStatus.SCHEDULED)
            .build();
        when(executionRepository.findById(executionId)).thenReturn(Optional.of(execution));

        processExecutionTxService.updateExecutionStatus(executionId, ProcessStatus.RUNNING);

        assertThat(execution.getStatus()).isEqualTo(ProcessStatus.RUNNING);
        verify(executionRepository).findById(executionId);
        verify(executionRepository).save(execution);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = "Connection refused")
    void failExecutionFromDeadLetterShouldFailExecutionAndIncompleteSteps(String failureMessage) {
        Instant executionStartedAt = Instant.now().minusSeconds(30);
        Instant runningStepStartedAt = Instant.now().minusSeconds(20);
        Instant completedStepAt = Instant.now().minusSeconds(10);
        ProcessExecutionStepEntity runningStep = ProcessExecutionStepEntity.builder()
            .id(UUID.randomUUID())
            .status(StepStatus.RUNNING)
            .startedAt(runningStepStartedAt)
            .build();
        ProcessExecutionStepEntity scheduledStep = ProcessExecutionStepEntity.builder()
            .id(UUID.randomUUID())
            .status(StepStatus.SCHEDULED)
            .build();
        ProcessExecutionStepEntity completedStep = ProcessExecutionStepEntity.builder()
            .id(UUID.randomUUID())
            .status(StepStatus.COMPLETED)
            .completedAt(completedStepAt)
            .build();
        ProcessExecutionEntity execution = ProcessExecutionEntity.builder()
            .id(executionId)
            .status(ProcessStatus.RUNNING)
            .startedAt(executionStartedAt)
            .steps(new ArrayList<>(List.of(runningStep, scheduledStep, completedStep)))
            .build();
        when(executionRepository.findById(executionId)).thenReturn(Optional.of(execution));

        processExecutionTxService.failExecutionFromDeadLetter(executionId, failureMessage);

        assertThat(execution.getStatus()).isEqualTo(ProcessStatus.FAILED);
        assertThat(execution.getFailureMessage()).isEqualTo(failureMessage);
        assertThat(execution.getStartedAt()).isEqualTo(executionStartedAt);
        assertThat(execution.getCompletedAt()).isNotNull();
        assertThat(runningStep.getStatus()).isEqualTo(StepStatus.FAILED);
        assertThat(runningStep.getStartedAt()).isEqualTo(runningStepStartedAt);
        assertThat(runningStep.getCompletedAt()).isEqualTo(execution.getCompletedAt());
        assertThat(scheduledStep.getStatus()).isEqualTo(StepStatus.SKIPPED);
        assertThat(scheduledStep.getStartedAt()).isEqualTo(execution.getCompletedAt());
        assertThat(scheduledStep.getCompletedAt()).isEqualTo(execution.getCompletedAt());
        assertThat(completedStep.getStatus()).isEqualTo(StepStatus.COMPLETED);
        assertThat(completedStep.getCompletedAt()).isEqualTo(completedStepAt);
        verify(executionRepository).save(execution);
    }

    @ParameterizedTest
    @EnumSource(value = ProcessStatus.class, names = {"COMPLETED", "CANCELED", "FAILED"})
    void failExecutionFromDeadLetterShouldPreserveTerminalExecution(ProcessStatus status) {
        Instant completedAt = Instant.now().minusSeconds(5);
        ProcessExecutionEntity execution = ProcessExecutionEntity.builder()
            .id(executionId)
            .status(status)
            .failureMessage("Original failure")
            .completedAt(completedAt)
            .steps(new ArrayList<>())
            .build();
        when(executionRepository.findById(executionId)).thenReturn(Optional.of(execution));

        processExecutionTxService.failExecutionFromDeadLetter(executionId, "Another failure");

        assertThat(execution.getStatus()).isEqualTo(status);
        assertThat(execution.getFailureMessage()).isEqualTo("Original failure");
        assertThat(execution.getCompletedAt()).isEqualTo(completedAt);
        verify(executionRepository, never()).save(any());
    }

    @Test
    void failExecutionFromDeadLetterShouldHandleExecutionNotFound() {
        when(executionRepository.findById(executionId)).thenReturn(Optional.empty());

        processExecutionTxService.failExecutionFromDeadLetter(executionId, "Connection refused");

        verify(executionRepository).findById(executionId);
        verify(executionRepository, never()).save(any());
    }

    @Test
    void updateStepStatusShouldAddNewStep() {
        ProcessExecutionEntity execution = ProcessExecutionEntity.builder()
                .id(executionId)
                .type(ProcessType.SECURITY_ANALYSIS.name())
                .caseUuid(caseUuid)
                .userId(userId)
                .status(ProcessStatus.RUNNING)
                .steps(new ArrayList<>())
                .build();
        when(executionRepository.findById(executionId)).thenReturn(Optional.of(execution));
        UUID stepId = UUID.randomUUID();
        UUID resultId = UUID.randomUUID();
        Instant startedAt = Instant.now();
        ProcessExecutionStep processExecutionStep = ProcessExecutionStep.builder()
                .id(stepId)
                .stepType("LOAD_FLOW")
                .status(StepStatus.RUNNING)
                .resultId(resultId)
                .resultType(ResultType.SECURITY_ANALYSIS)
                .startedAt(startedAt)
                .build();

        processExecutionTxService.updateStepStatus(executionId, processExecutionStep);

        verify(executionRepository).findById(executionId);
        assertThat(execution.getSteps()).hasSize(1);
        ProcessExecutionStepEntity addedStep = execution.getSteps().getFirst();
        assertThat(addedStep.getId()).isEqualTo(stepId);
        assertThat(addedStep.getStepType()).isEqualTo("LOAD_FLOW");
        assertThat(addedStep.getStatus()).isEqualTo(StepStatus.RUNNING);
        assertThat(addedStep.getResultId()).isEqualTo(resultId);
        assertThat(addedStep.getResultType()).isEqualTo(ResultType.SECURITY_ANALYSIS);
        assertThat(addedStep.getStartedAt()).isEqualTo(startedAt);
        verify(executionRepository).save(execution);
    }

    @Test
    void updateStepStatusShouldUpdateExistingStep() {
        UUID stepId = UUID.randomUUID();
        UUID originalResultId = UUID.randomUUID();
        UUID newResultId = UUID.randomUUID();
        Instant startedAt = Instant.now().minusSeconds(60);
        Instant completedAt = Instant.now();
        ProcessExecutionStepEntity existingStep = ProcessExecutionStepEntity.builder()
                .id(stepId)
                .stepType("LOAD_FLOW")
                .status(StepStatus.RUNNING)
                .resultId(originalResultId)
                .startedAt(startedAt)
                .build();
        ProcessExecutionEntity execution = ProcessExecutionEntity.builder()
                .id(executionId)
                .type(ProcessType.SECURITY_ANALYSIS.name())
                .caseUuid(caseUuid)
                .userId(userId)
                .status(ProcessStatus.RUNNING)
                .steps(new ArrayList<>(List.of(existingStep)))
                .build();
        when(executionRepository.findById(executionId)).thenReturn(Optional.of(execution));
        ProcessExecutionStep updateDto = ProcessExecutionStep.builder()
                .id(stepId)
                .stepType("LOAD_FLOW_UPDATED")
                .status(StepStatus.COMPLETED)
                .resultId(newResultId)
                .resultType(ResultType.SECURITY_ANALYSIS)
                .startedAt(startedAt)
                .completedAt(completedAt)
                .build();

        processExecutionTxService.updateStepStatus(executionId, updateDto);

        verify(executionRepository).findById(executionId);
        assertThat(execution.getSteps()).hasSize(1);
        ProcessExecutionStepEntity updatedStep = execution.getSteps().getFirst();
        assertThat(updatedStep.getId()).isEqualTo(stepId);
        assertThat(updatedStep.getStepType()).isEqualTo("LOAD_FLOW_UPDATED");
        assertThat(updatedStep.getStatus()).isEqualTo(StepStatus.COMPLETED);
        assertThat(updatedStep.getResultId()).isEqualTo(newResultId);
        assertThat(updatedStep.getResultType()).isEqualTo(ResultType.SECURITY_ANALYSIS);
        assertThat(updatedStep.getCompletedAt()).isEqualTo(completedAt);
        verify(executionRepository).save(execution);
    }

    @Test
    void updateStepsStatusesShouldUpdateExistingSteps() {
        UUID stepId1 = UUID.randomUUID();
        UUID stepId2 = UUID.randomUUID();
        UUID originalResultId1 = UUID.randomUUID();
        UUID originalResultId2 = UUID.randomUUID();
        UUID newResultId1 = UUID.randomUUID();
        UUID newResultId2 = UUID.randomUUID();
        Instant startedAt1 = Instant.now().minusSeconds(60);
        Instant startedAt2 = Instant.now().minusSeconds(40);
        Instant completedAt1 = Instant.now();
        Instant completedAt2 = Instant.now();

        ProcessExecutionStepEntity existingStep1 = ProcessExecutionStepEntity.builder()
            .id(stepId1)
            .stepType("LOAD_NETWORK")
            .status(StepStatus.RUNNING)
            .resultId(originalResultId1)
            .startedAt(startedAt1)
            .build();
        ProcessExecutionStepEntity existingStep2 = ProcessExecutionStepEntity.builder()
            .id(stepId2)
            .stepType("LOAD_FLOW")
            .status(StepStatus.RUNNING)
            .resultId(originalResultId2)
            .startedAt(startedAt2)
            .build();
        ProcessExecutionEntity execution = ProcessExecutionEntity.builder()
            .id(executionId)
            .type(ProcessType.SECURITY_ANALYSIS.name())
            .caseUuid(caseUuid)
            .userId(userId)
            .status(ProcessStatus.RUNNING)
            .steps(new ArrayList<>(List.of(existingStep1, existingStep2)))
            .build();
        when(executionRepository.findById(executionId)).thenReturn(Optional.of(execution));
        ProcessExecutionStep updateDto1 = ProcessExecutionStep.builder()
            .id(stepId1)
            .stepType("LOAD_NETWORK_UPDATED")
            .status(StepStatus.COMPLETED)
            .resultId(newResultId1)
            .resultType(ResultType.SECURITY_ANALYSIS)
            .startedAt(startedAt1)
            .completedAt(completedAt1)
            .build();
        ProcessExecutionStep updateDto2 = ProcessExecutionStep.builder()
            .id(stepId2)
            .stepType("LOAD_FLOW_UPDATED")
            .status(StepStatus.COMPLETED)
            .resultId(newResultId2)
            .resultType(ResultType.SECURITY_ANALYSIS)
            .startedAt(startedAt2)
            .completedAt(completedAt2)
            .build();
        processExecutionTxService.updateStepsStatuses(executionId, List.of(updateDto1, updateDto2));

        verify(executionRepository).findById(executionId);
        assertThat(execution.getSteps()).hasSize(2);
        ProcessExecutionStepEntity updatedStep1 = execution.getSteps().get(0);
        assertThat(updatedStep1.getId()).isEqualTo(stepId1);
        assertThat(updatedStep1.getStepType()).isEqualTo("LOAD_NETWORK_UPDATED");
        assertThat(updatedStep1.getStatus()).isEqualTo(StepStatus.COMPLETED);
        assertThat(updatedStep1.getResultId()).isEqualTo(newResultId1);
        assertThat(updatedStep1.getResultType()).isEqualTo(ResultType.SECURITY_ANALYSIS);
        assertThat(updatedStep1.getCompletedAt()).isEqualTo(completedAt1);

        ProcessExecutionStepEntity updatedStep2 = execution.getSteps().get(1);
        assertThat(updatedStep2.getId()).isEqualTo(stepId2);
        assertThat(updatedStep2.getStepType()).isEqualTo("LOAD_FLOW_UPDATED");
        assertThat(updatedStep2.getStatus()).isEqualTo(StepStatus.COMPLETED);
        assertThat(updatedStep2.getResultId()).isEqualTo(newResultId2);
        assertThat(updatedStep2.getResultType()).isEqualTo(ResultType.SECURITY_ANALYSIS);
        assertThat(updatedStep2.getCompletedAt()).isEqualTo(completedAt2);

        verify(executionRepository).save(execution);
    }

    private ProcessExecutionEntity buildExecutionWithSteps(ProcessExecutionStepEntity... steps) {
        return ProcessExecutionEntity.builder()
            .id(executionId)
            .type(ProcessType.SECURITY_ANALYSIS.name())
            .caseUuid(caseUuid)
            .userId(userId)
            .status(ProcessStatus.RUNNING)
            .steps(new ArrayList<>(List.of(steps)))
            .build();
    }

    @ParameterizedTest
    @EnumSource(value = StepStatus.class, names = {"COMPLETED", "FAILED", "SKIPPED", "CANCELED"})
    void updateStepStatusShouldRejectAnyUpdateOfFinalStep(StepStatus finalStatus) {
        UUID stepId = UUID.randomUUID();
        Instant completedAt = Instant.now().minusSeconds(5);
        ProcessExecutionStepEntity existingStep = ProcessExecutionStepEntity.builder()
            .id(stepId)
            .stepType("LOAD_FLOW")
            .status(finalStatus)
            .completedAt(completedAt)
            .build();
        ProcessExecutionEntity execution = buildExecutionWithSteps(existingStep);
        when(executionRepository.findById(executionId)).thenReturn(Optional.of(execution));

        for (StepStatus requested : StepStatus.values()) {
            if (requested == finalStatus) {
                continue;
            }
            processExecutionTxService.updateStepStatus(executionId, ProcessExecutionStep.builder()
                .id(stepId)
                .stepType("OTHER_TYPE")
                .status(requested)
                .startedAt(Instant.now())
                .build());

            ProcessExecutionStepEntity step = execution.getSteps().getFirst();
            assertThat(execution.getSteps()).as("%s -> %s", finalStatus, requested).hasSize(1);
            assertThat(step.getStatus()).as("%s -> %s", finalStatus, requested).isEqualTo(finalStatus);
            assertThat(step.getStepType()).isEqualTo("LOAD_FLOW");
            assertThat(step.getStartedAt()).isNull();
            assertThat(step.getCompletedAt()).isEqualTo(completedAt);
        }
    }

    @Test
    void updateStepStatusShouldApplyRunningToCompleted() {
        UUID stepId = UUID.randomUUID();
        ProcessExecutionStepEntity existingStep = ProcessExecutionStepEntity.builder()
            .id(stepId).stepType("LOAD_FLOW").status(StepStatus.RUNNING).build();
        ProcessExecutionEntity execution = buildExecutionWithSteps(existingStep);
        when(executionRepository.findById(executionId)).thenReturn(Optional.of(execution));

        processExecutionTxService.updateStepStatus(executionId, ProcessExecutionStep.builder()
            .id(stepId).stepType("LOAD_FLOW").status(StepStatus.COMPLETED).completedAt(Instant.now()).build());

        assertThat(execution.getSteps().getFirst().getStatus()).isEqualTo(StepStatus.COMPLETED);
        verify(executionRepository).save(execution);
    }

    @ParameterizedTest
    @EnumSource(value = StepStatus.class, names = {"SCHEDULED", "RUNNING"})
    void updateStepStatusShouldApplyCanceled(StepStatus initialStatus) {
        UUID stepId = UUID.randomUUID();
        ProcessExecutionStepEntity existingStep = ProcessExecutionStepEntity.builder()
            .id(stepId).stepType("LOAD_FLOW").status(initialStatus).build();
        ProcessExecutionEntity execution = buildExecutionWithSteps(existingStep);
        when(executionRepository.findById(executionId)).thenReturn(Optional.of(execution));

        processExecutionTxService.updateStepStatus(executionId, ProcessExecutionStep.builder()
            .id(stepId).stepType("LOAD_FLOW").status(StepStatus.CANCELED).completedAt(Instant.now()).build());

        assertThat(execution.getSteps().getFirst().getStatus()).isEqualTo(StepStatus.CANCELED);
        assertThat(execution.getSteps().getFirst().getCompletedAt()).isNotNull();
    }

    @Test
    void updateStepStatusShouldRejectSkippedToRunning() {
        UUID stepId = UUID.randomUUID();
        ProcessExecutionStepEntity existingStep = ProcessExecutionStepEntity.builder()
            .id(stepId).stepType("LOAD_FLOW").status(StepStatus.SKIPPED).build();
        ProcessExecutionEntity execution = buildExecutionWithSteps(existingStep);
        when(executionRepository.findById(executionId)).thenReturn(Optional.of(execution));

        processExecutionTxService.updateStepStatus(executionId, ProcessExecutionStep.builder()
            .id(stepId).stepType("LOAD_FLOW").status(StepStatus.RUNNING).build());

        assertThat(execution.getSteps().getFirst().getStatus()).isEqualTo(StepStatus.SKIPPED);
    }

    @Test
    void updateStepStatusShouldApplySameStatusAndMergeOtherFields() {
        UUID stepId = UUID.randomUUID();
        UUID resultId = UUID.randomUUID();
        ProcessExecutionStepEntity existingStep = ProcessExecutionStepEntity.builder()
            .id(stepId).stepType("LOAD_FLOW").status(StepStatus.RUNNING).build();
        ProcessExecutionEntity execution = buildExecutionWithSteps(existingStep);
        when(executionRepository.findById(executionId)).thenReturn(Optional.of(execution));

        processExecutionTxService.updateStepStatus(executionId, ProcessExecutionStep.builder()
            .id(stepId).stepType("LOAD_FLOW").status(StepStatus.RUNNING).resultId(resultId).resultType(ResultType.SECURITY_ANALYSIS).build());

        assertThat(execution.getSteps().getFirst().getStatus()).isEqualTo(StepStatus.RUNNING);
        assertThat(execution.getSteps().getFirst().getResultId()).isEqualTo(resultId);
        verify(executionRepository).save(execution);
    }

    @Test
    void updateStepsStatusesShouldSkipOnlyForbiddenStepsAndInsertNewOnes() {
        UUID completedStepId = UUID.randomUUID();
        UUID runningStepId = UUID.randomUUID();
        UUID newStepId = UUID.randomUUID();
        ProcessExecutionStepEntity completedStep = ProcessExecutionStepEntity.builder()
            .id(completedStepId).stepType("LOAD_NETWORK").status(StepStatus.COMPLETED).build();
        ProcessExecutionStepEntity runningStep = ProcessExecutionStepEntity.builder()
            .id(runningStepId).stepType("LOAD_FLOW").status(StepStatus.RUNNING).build();
        ProcessExecutionEntity execution = buildExecutionWithSteps(completedStep, runningStep);
        when(executionRepository.findById(executionId)).thenReturn(Optional.of(execution));

        processExecutionTxService.updateStepsStatuses(executionId, List.of(
            ProcessExecutionStep.builder().id(completedStepId).stepType("LOAD_NETWORK").status(StepStatus.RUNNING).build(),
            ProcessExecutionStep.builder().id(runningStepId).stepType("LOAD_FLOW").status(StepStatus.COMPLETED).build(),
            ProcessExecutionStep.builder().id(newStepId).stepType("SECURITY_ANALYSIS").status(StepStatus.SCHEDULED).build()
        ));

        assertThat(execution.getSteps()).hasSize(3);
        assertThat(execution.getSteps().get(0).getStatus()).isEqualTo(StepStatus.COMPLETED);
        assertThat(execution.getSteps().get(1).getStatus()).isEqualTo(StepStatus.COMPLETED);
        assertThat(execution.getSteps().get(2).getId()).isEqualTo(newStepId);
        assertThat(execution.getSteps().get(2).getStatus()).isEqualTo(StepStatus.SCHEDULED);
        verify(executionRepository).save(execution);
    }

    @Test
    void getReportIdShouldReturnExecutionReportId() {
        ProcessExecutionStepEntity step0 = ProcessExecutionStepEntity.builder()
                .id(UUID.randomUUID())
                .stepOrder(0)
                .build();
        ProcessExecutionStepEntity step1 = ProcessExecutionStepEntity.builder()
                .id(UUID.randomUUID())
                .stepOrder(1)
                .build();
        ProcessExecutionEntity execution = ProcessExecutionEntity.builder()
                .id(executionId)
                .reportId(reportId)
                .userId(userId)
                .steps(List.of(step0, step1))
                .build();
        when(executionRepository.findById(executionId)).thenReturn(Optional.of(execution));

        Optional<UUID> result = processExecutionTxService.getReportId(executionId);
        assertThat(result).contains(reportId);

        verify(executionRepository).findById(executionId);
    }

    @Test
    void getReportIdShouldReturnEmptyWhenExecutionNotFound() {
        UUID executionUuid = UUID.randomUUID();
        when(executionRepository.findById(executionUuid)).thenReturn(Optional.empty());

        Optional<UUID> reports = processExecutionTxService.getReportId(executionUuid);

        assertThat(reports).isNotPresent();
        verify(executionRepository).findById(executionUuid);
    }

    @Test
    void getResultInfosShouldReturnResultInfos() {
        UUID resultId1 = UUID.randomUUID();
        UUID resultId2 = UUID.randomUUID();
        ProcessExecutionStepEntity step0 = ProcessExecutionStepEntity.builder()
                .id(UUID.randomUUID())
                .stepOrder(0)
                .resultId(resultId1)
                .resultType(ResultType.SECURITY_ANALYSIS)
                .build();
        ProcessExecutionStepEntity step1 = ProcessExecutionStepEntity.builder()
                .id(UUID.randomUUID())
                .stepOrder(1)
                .resultId(resultId2)
                .resultType(ResultType.SECURITY_ANALYSIS)
                .build();
        ProcessExecutionEntity execution = ProcessExecutionEntity.builder()
                .id(executionId)
                .steps(List.of(step0, step1))
                .userId(userId)
                .build();
        when(executionRepository.findById(executionId)).thenReturn(Optional.of(execution));

        Optional<List<ResultInfos>> results = processExecutionTxService.getResultInfos(executionId);

        assertThat(results).isPresent();
        assertThat(results.get()).usingRecursiveComparison().isEqualTo(List.of(
                new ResultInfos(resultId1, ResultType.SECURITY_ANALYSIS),
                new ResultInfos(resultId2, ResultType.SECURITY_ANALYSIS)
        ));
        verify(executionRepository).findById(executionId);
    }

    @Test
    void getResultsShouldReturnEmptyWhenExecutionNotFound() {
        UUID executionUuid = UUID.randomUUID();
        when(executionRepository.findById(executionUuid)).thenReturn(Optional.empty());

        Optional<List<ResultInfos>> results = processExecutionTxService.getResultInfos(executionUuid);

        assertThat(results).isEmpty();
        verify(executionRepository).findById(executionUuid);
    }

    @Test
    void getProcessExecutions() {
        UUID execution1Uuid = UUID.randomUUID();
        UUID case1Uuid = UUID.randomUUID();
        String case1Name = "case1";
        UUID config1Uuid = UUID.randomUUID();
        UUID report1Uuid = UUID.randomUUID();
        Instant scheduledAt1 = Instant.now().minusSeconds(60);
        Instant startedAt1 = Instant.now().minusSeconds(30);
        Instant completedAt1 = Instant.now();
        ProcessExecutionEntity execution1 = ProcessExecutionEntity.builder()
            .id(execution1Uuid)
            .type(ProcessType.SECURITY_ANALYSIS.name())
            .caseUuid(case1Uuid)
            .caseName(case1Name)
            .processConfigId(config1Uuid)
            .status(ProcessStatus.COMPLETED)
            .triggerType(ProcessExecutionTriggerType.MANUAL)
            .executionEnvName("env1")
            .scheduledAt(scheduledAt1)
            .startedAt(startedAt1)
            .completedAt(completedAt1)
            .reportId(report1Uuid)
            .userId("user1")
            .build();

        UUID execution2Uuid = UUID.randomUUID();
        UUID case2Uuid = UUID.randomUUID();
        String case2Name = "case2";
        UUID config2Uuid = UUID.randomUUID();
        UUID report2Uuid = UUID.randomUUID();
        Instant scheduledAt2 = Instant.now().minusSeconds(90);
        Instant startedAt2 = Instant.now().minusSeconds(80);
        ProcessExecutionEntity execution2 = ProcessExecutionEntity.builder()
            .id(execution2Uuid)
            .type(ProcessType.LOADFLOW.name())
            .caseUuid(case2Uuid)
            .caseName(case2Name)
            .processConfigId(config2Uuid)
            .status(ProcessStatus.RUNNING)
            .triggerType(ProcessExecutionTriggerType.MANUAL)
            .executionEnvName("env2")
            .scheduledAt(scheduledAt2)
            .startedAt(startedAt2)
            .reportId(report2Uuid)
            .userId("user2")
            .build();

        when(executionRepository.findAllByScheduledAtIsNotNullOrderByScheduledAtDesc()).thenReturn(List.of(execution2, execution1));

        List<ProcessExecution> result = processExecutionTxService.getProcessExecutions();

        ProcessExecution processExecution1 = new ProcessExecution(
            execution1Uuid, ProcessType.SECURITY_ANALYSIS.name(), case1Uuid, case1Name, config1Uuid, ProcessStatus.COMPLETED,
            ProcessExecutionTriggerType.MANUAL, "env1", scheduledAt1, startedAt1, completedAt1, report1Uuid, "user1", null, false, false
        );
        ProcessExecution processExecution2 = new ProcessExecution(
            execution2Uuid, ProcessType.LOADFLOW.name(), case2Uuid, case2Name, config2Uuid, ProcessStatus.RUNNING,
            ProcessExecutionTriggerType.MANUAL, "env2", scheduledAt2, startedAt2, null, report2Uuid, "user2", null, false, false
        );

        assertThat(result).hasSize(2).containsExactly(processExecution2, processExecution1);
        verify(executionRepository).findAllByScheduledAtIsNotNullOrderByScheduledAtDesc();
    }

    @Test
    void getAutomaticProcessExecutionsShouldReturnEmptyWhenThereAreNoExecutions() {
        List<ProcessExecution> result = processExecutionTxService.getAutomaticProcessExecutions();

        assertThat(result).isEmpty();
    }

    @Test
    void getAutomaticProcessExecutionsShouldReturnFailedExecutionsWhenThereAreNoCompletedExecutions() {
        ProcessExecutionEntity securityAnalysisFailure = buildAutomaticExecution(
            ProcessType.SECURITY_ANALYSIS, ProcessStatus.FAILED, "2026-01-01T10:00:00Z");
        ProcessExecutionEntity loadflowFailure = buildAutomaticExecution(
            ProcessType.LOADFLOW, ProcessStatus.FAILED, "2026-01-01T11:00:00Z");

        when(executionRepository.findTop3ByTypeAndTriggerTypeAndStatusOrderByScheduledAtDesc(
            ProcessType.SECURITY_ANALYSIS.name(), ProcessExecutionTriggerType.AUTO, ProcessStatus.COMPLETED))
            .thenReturn(List.of());
        when(executionRepository.findFirstByTypeAndTriggerTypeAndStatusOrderByScheduledAtDesc(
            ProcessType.SECURITY_ANALYSIS.name(), ProcessExecutionTriggerType.AUTO, ProcessStatus.FAILED))
            .thenReturn(Optional.of(securityAnalysisFailure));
        when(executionRepository.findTop3ByTypeAndTriggerTypeAndStatusOrderByScheduledAtDesc(
            ProcessType.LOADFLOW.name(), ProcessExecutionTriggerType.AUTO, ProcessStatus.COMPLETED))
            .thenReturn(List.of());
        when(executionRepository.findFirstByTypeAndTriggerTypeAndStatusOrderByScheduledAtDesc(
            ProcessType.LOADFLOW.name(), ProcessExecutionTriggerType.AUTO, ProcessStatus.FAILED))
            .thenReturn(Optional.of(loadflowFailure));

        List<ProcessExecution> result = processExecutionTxService.getAutomaticProcessExecutions();

        assertThat(result).extracting(ProcessExecution::id)
            .containsExactly(loadflowFailure.getId(), securityAnalysisFailure.getId());
    }

    @Test
    void getAutomaticProcessExecutionsShouldReturnCompletedExecutionsWhenThereAreNoFailures() {
        List<ProcessExecutionEntity> securityAnalysisCompletions = List.of(
            buildAutomaticExecution(ProcessType.SECURITY_ANALYSIS, ProcessStatus.COMPLETED, "2026-01-01T12:00:00Z"),
            buildAutomaticExecution(ProcessType.SECURITY_ANALYSIS, ProcessStatus.COMPLETED, "2026-01-01T11:00:00Z"));
        List<ProcessExecutionEntity> loadflowCompletions = List.of(
            buildAutomaticExecution(ProcessType.LOADFLOW, ProcessStatus.COMPLETED, "2026-01-01T14:00:00Z"),
            buildAutomaticExecution(ProcessType.LOADFLOW, ProcessStatus.COMPLETED, "2026-01-01T13:00:00Z"));

        when(executionRepository.findTop3ByTypeAndTriggerTypeAndStatusOrderByScheduledAtDesc(
            ProcessType.SECURITY_ANALYSIS.name(), ProcessExecutionTriggerType.AUTO, ProcessStatus.COMPLETED))
            .thenReturn(securityAnalysisCompletions);
        when(executionRepository.findFirstByTypeAndTriggerTypeAndStatusOrderByScheduledAtDesc(
            ProcessType.SECURITY_ANALYSIS.name(), ProcessExecutionTriggerType.AUTO, ProcessStatus.FAILED))
            .thenReturn(Optional.empty());
        when(executionRepository.findTop3ByTypeAndTriggerTypeAndStatusOrderByScheduledAtDesc(
            ProcessType.LOADFLOW.name(), ProcessExecutionTriggerType.AUTO, ProcessStatus.COMPLETED))
            .thenReturn(loadflowCompletions);
        when(executionRepository.findFirstByTypeAndTriggerTypeAndStatusOrderByScheduledAtDesc(
            ProcessType.LOADFLOW.name(), ProcessExecutionTriggerType.AUTO, ProcessStatus.FAILED))
            .thenReturn(Optional.empty());

        List<ProcessExecution> result = processExecutionTxService.getAutomaticProcessExecutions();

        assertThat(result).extracting(ProcessExecution::id)
            .containsExactly(
                loadflowCompletions.get(0).getId(),
                loadflowCompletions.get(1).getId(),
                securityAnalysisCompletions.get(0).getId(),
                securityAnalysisCompletions.get(1).getId());
    }

    @Test
    void getAutomaticProcessExecutionsShouldKeepOnlyFailuresNewerThanOldestCompletedExecutionPerType() {
        List<ProcessExecutionEntity> securityAnalysisCompletions = List.of(
            buildAutomaticExecution(ProcessType.SECURITY_ANALYSIS, ProcessStatus.COMPLETED, "2026-01-01T12:00:00Z"),
            buildAutomaticExecution(ProcessType.SECURITY_ANALYSIS, ProcessStatus.COMPLETED, "2026-01-01T11:00:00Z"),
            buildAutomaticExecution(ProcessType.SECURITY_ANALYSIS, ProcessStatus.COMPLETED, "2026-01-01T10:00:00Z"));
        ProcessExecutionEntity securityAnalysisFailure = buildAutomaticExecution(
            ProcessType.SECURITY_ANALYSIS, ProcessStatus.FAILED, "2026-01-01T13:00:00Z");

        List<ProcessExecutionEntity> loadflowCompletions = List.of(
            buildAutomaticExecution(ProcessType.LOADFLOW, ProcessStatus.COMPLETED, "2026-01-01T16:00:00Z"),
            buildAutomaticExecution(ProcessType.LOADFLOW, ProcessStatus.COMPLETED, "2026-01-01T15:00:00Z"),
            buildAutomaticExecution(ProcessType.LOADFLOW, ProcessStatus.COMPLETED, "2026-01-01T14:00:00Z"));
        ProcessExecutionEntity loadflowFailure = buildAutomaticExecution(
            ProcessType.LOADFLOW, ProcessStatus.FAILED, "2026-01-01T13:00:00Z");

        when(executionRepository.findTop3ByTypeAndTriggerTypeAndStatusOrderByScheduledAtDesc(
            ProcessType.SECURITY_ANALYSIS.name(), ProcessExecutionTriggerType.AUTO, ProcessStatus.COMPLETED))
            .thenReturn(securityAnalysisCompletions);
        when(executionRepository.findFirstByTypeAndTriggerTypeAndStatusOrderByScheduledAtDesc(
            ProcessType.SECURITY_ANALYSIS.name(), ProcessExecutionTriggerType.AUTO, ProcessStatus.FAILED))
            .thenReturn(Optional.of(securityAnalysisFailure));
        when(executionRepository.findTop3ByTypeAndTriggerTypeAndStatusOrderByScheduledAtDesc(
            ProcessType.LOADFLOW.name(), ProcessExecutionTriggerType.AUTO, ProcessStatus.COMPLETED))
            .thenReturn(loadflowCompletions);
        when(executionRepository.findFirstByTypeAndTriggerTypeAndStatusOrderByScheduledAtDesc(
            ProcessType.LOADFLOW.name(), ProcessExecutionTriggerType.AUTO, ProcessStatus.FAILED))
            .thenReturn(Optional.of(loadflowFailure));

        List<ProcessExecution> result = processExecutionTxService.getAutomaticProcessExecutions();

        assertThat(result).extracting(ProcessExecution::id)
            .containsExactly(
                loadflowCompletions.get(0).getId(),
                loadflowCompletions.get(1).getId(),
                loadflowCompletions.get(2).getId(),
                securityAnalysisFailure.getId(),
                securityAnalysisCompletions.get(0).getId(),
                securityAnalysisCompletions.get(1).getId(),
                securityAnalysisCompletions.get(2).getId());
    }

    private ProcessExecutionEntity buildAutomaticExecution(ProcessType type, ProcessStatus status, String scheduledAt) {
        return ProcessExecutionEntity.builder()
            .id(UUID.randomUUID())
            .type(type.name())
            .caseUuid(caseUuid)
            .processConfigId(UUID.randomUUID())
            .status(status)
            .triggerType(ProcessExecutionTriggerType.AUTO)
            .scheduledAt(Instant.parse(scheduledAt))
            .userId("Automatic")
            .build();
    }

    @Test
    void getExecutionReturnsExecution() {
        UUID executionUuid = UUID.randomUUID();
        UUID configUuid = UUID.randomUUID();
        UUID reportUuid = UUID.randomUUID();
        Instant scheduledAt = Instant.now().minusSeconds(60);
        Instant startedAt = Instant.now().minusSeconds(30);
        Instant completedAt = Instant.now();
        ProcessExecutionEntity processExecutionEntity = ProcessExecutionEntity.builder()
            .id(executionUuid)
            .type(ProcessType.SECURITY_ANALYSIS.name())
            .caseUuid(caseUuid)
            .caseName(caseName)
            .processConfigId(configUuid)
            .status(ProcessStatus.COMPLETED)
            .triggerType(ProcessExecutionTriggerType.MANUAL)
            .executionEnvName("env1")
            .scheduledAt(scheduledAt)
            .startedAt(startedAt)
            .completedAt(completedAt)
            .reportId(reportUuid)
            .userId("user1")
            .build();
        ProcessExecution processExecution = new ProcessExecution(
            executionUuid, ProcessType.SECURITY_ANALYSIS.name(), caseUuid, caseName, configUuid, ProcessStatus.COMPLETED,
            ProcessExecutionTriggerType.MANUAL, "env1", scheduledAt, startedAt, completedAt, reportUuid, "user1", null, false, false
        );

        when(executionRepository.findById(executionUuid)).thenReturn(Optional.of(processExecutionEntity));

        Optional<ProcessExecution> result = processExecutionTxService.getExecution(executionUuid);

        assertThat(result).contains(processExecution);
        verify(executionRepository).findById(executionUuid);
    }

    @Test
    void getExecutionNotFoundReturnsEmpty() {
        UUID executionUuid = UUID.randomUUID();

        when(executionRepository.findById(executionUuid)).thenReturn(Optional.empty());

        Optional<ProcessExecution> result = processExecutionTxService.getExecution(executionUuid);

        assertThat(result).isEmpty();
        verify(executionRepository).findById(executionUuid);
    }

    @Test
    void updateExecutionRetainedShouldUpdateAndReturnExecution() {
        ProcessExecutionEntity execution = ProcessExecutionEntity.builder()
            .id(executionId)
            .type(ProcessType.SECURITY_ANALYSIS.name())
            .caseUuid(caseUuid)
            .processConfigId(UUID.randomUUID())
            .status(ProcessStatus.COMPLETED)
            .triggerType(ProcessExecutionTriggerType.MANUAL)
            .userId(userId)
            .retained(false)
            .build();
        when(executionRepository.findById(executionId)).thenReturn(Optional.of(execution));
        when(executionRepository.save(execution)).thenReturn(execution);

        Optional<ProcessExecution> result = processExecutionTxService.updateExecutionRetained(executionId, true);

        assertThat(result).isPresent().get().extracting(ProcessExecution::retained).isEqualTo(true);
        assertThat(execution.isRetained()).isTrue();
        verify(executionRepository).save(execution);
    }

    @Test
    void updateExecutionRetainedShouldReturnEmptyWhenExecutionNotFound() {
        when(executionRepository.findById(executionId)).thenReturn(Optional.empty());

        Optional<ProcessExecution> result = processExecutionTxService.updateExecutionRetained(executionId, true);

        assertThat(result).isEmpty();
        verify(executionRepository, never()).save(any());
    }

    @Test
    void getStepsInfos() {
        UUID executionUuid = UUID.randomUUID();
        UUID stepId1 = UUID.randomUUID();
        UUID stepId2 = UUID.randomUUID();
        Instant startedAt1 = Instant.now();
        ProcessExecutionEntity execution = ProcessExecutionEntity.builder()
            .id(executionUuid)
            .type(ProcessType.SECURITY_ANALYSIS.name())
            .steps(List.of(ProcessExecutionStepEntity.builder().id(stepId1).stepType("loadNetwork").stepOrder(0).status(StepStatus.RUNNING).startedAt(startedAt1).build(),
                ProcessExecutionStepEntity.builder().id(stepId2).stepType("applyModifs").stepOrder(1).status(StepStatus.SCHEDULED).build()))
            .build();

        when(executionRepository.findById(executionUuid)).thenReturn(Optional.of(execution));

        Optional<List<ProcessExecutionStep>> result = processExecutionTxService.getStepsInfos(executionUuid);

        ProcessExecutionStep processExecutionStep1 = new ProcessExecutionStep(stepId1, "loadNetwork", 0, StepStatus.RUNNING, null, null, startedAt1, null);
        ProcessExecutionStep processExecutionStep2 = new ProcessExecutionStep(stepId2, "applyModifs", 1, StepStatus.SCHEDULED, null, null, null, null);

        assertThat(result).isPresent();
        assertThat(result.get()).hasSize(2).containsExactly(processExecutionStep1, processExecutionStep2);
        verify(executionRepository).findById(executionUuid);
    }

    @Test
    void getStepsInfosShouldReturnEmptyWhenExecutionNotFound() {
        UUID executionUuid = UUID.randomUUID();
        when(executionRepository.findById(executionUuid)).thenReturn(Optional.empty());

        Optional<List<ProcessExecutionStep>> result = processExecutionTxService.getStepsInfos(executionUuid);

        assertThat(result).isEmpty();
        verify(executionRepository).findById(executionUuid);
    }

    @Test
    void getStepsInfosShouldReturnEmptyListWhenNoSteps() {
        UUID executionUuid = UUID.randomUUID();
        ProcessExecutionEntity execution = ProcessExecutionEntity.builder()
            .id(executionUuid)
            .type(ProcessType.SECURITY_ANALYSIS.name())
            .steps(null)
            .build();
        when(executionRepository.findById(executionUuid)).thenReturn(Optional.of(execution));

        Optional<List<ProcessExecutionStep>> result = processExecutionTxService.getStepsInfos(executionUuid);

        assertThat(result).isPresent();
        assertThat(result.get()).isEmpty();
    }

    @Test
    void deleteExecutionShouldDeleteExecutionAndReturnResultsAndReports() {
        UUID resultId1 = UUID.randomUUID();
        UUID resultId2 = UUID.randomUUID();
        ProcessExecutionStepEntity step0 = ProcessExecutionStepEntity.builder()
            .id(UUID.randomUUID())
            .stepOrder(0)
            .resultId(resultId1)
            .build();
        ProcessExecutionStepEntity step1 = ProcessExecutionStepEntity.builder()
            .id(UUID.randomUUID())
            .stepOrder(1)
            .resultId(resultId2)
            .resultType(ResultType.SECURITY_ANALYSIS)
            .build();
        ProcessExecutionEntity execution = ProcessExecutionEntity.builder()
            .id(executionId)
            .type(ProcessType.SECURITY_ANALYSIS.name())
            .reportId(reportId)
            .steps(List.of(step0, step1))
            .debugFileLocation(debugFileLocation)
            .build();

        when(executionRepository.findById(executionId)).thenReturn(Optional.of(execution));
        doNothing().when(executionRepository).delete(execution);

        Optional<ProcessDeletionInfos> processDeletionInfos = processExecutionTxService.deleteExecution(executionId);
        assertThat(processDeletionInfos.get()).usingRecursiveComparison()
            .isEqualTo(new ProcessDeletionInfos(ProcessType.SECURITY_ANALYSIS.name(), reportId, List.of(new ResultInfos(resultId2, ResultType.SECURITY_ANALYSIS)), debugFileLocation));

        verify(executionRepository).findById(executionId);
        verify(executionRepository).delete(execution);
    }

    @Test
    void deleteRetainedExecutionShouldThrowBusinessException() {
        ProcessExecutionEntity execution = ProcessExecutionEntity.builder()
            .id(executionId)
            .reportId(reportId)
            .retained(true)
            .build();

        when(executionRepository.findById(executionId)).thenReturn(Optional.of(execution));

        assertThatThrownBy(() -> processExecutionTxService.deleteExecution(executionId))
            .isInstanceOf(MonitorServerException.class)
            .extracting(exception -> ((MonitorServerException) exception).getErrorCode())
            .isEqualTo(MonitorServerBusinessErrorCode.EXECUTION_RETAINED);

        verify(executionRepository).findById(executionId);
        verify(executionRepository, never()).delete(any(ProcessExecutionEntity.class));
    }

    @Test
    void deleteExecutionShouldReturnFalseWhenExecutionNotFound() {
        when(executionRepository.findById(executionId)).thenReturn(Optional.empty());

        Optional<ProcessDeletionInfos> deletedExecution = processExecutionTxService.deleteExecution(executionId);
        assertThat(deletedExecution).isNotPresent();

        verify(executionRepository).findById(executionId);
        verifyNoMoreInteractions(executionRepository);
    }

    @Test
    void getExistingDebugInfo() {
        ProcessExecutionEntity execution = new ProcessExecutionEntity();
        execution.setDebugFileLocation(debugFileLocation);

        when(executionRepository.findById(executionId)).thenReturn(Optional.of(execution));

        Optional<String> result = processExecutionTxService.getDebugFileLocation(executionId);

        assertThat(result).isPresent();
        assertThat(result.get()).contains(debugFileLocation);

        verify(executionRepository).findById(executionId);
    }

    @Test
    void getNotExistingExecutionDebugInfo() {
        when(executionRepository.findById(executionId)).thenReturn(Optional.empty());

        Optional<String> result = processExecutionTxService.getDebugFileLocation(executionId);

        assertThat(result).isEmpty();

        verify(executionRepository).findById(executionId);
    }

    @Test
    void getExecutionWithoutDebugInfo() {
        ProcessExecutionEntity execution = new ProcessExecutionEntity();

        when(executionRepository.findById(executionId)).thenReturn(Optional.of(execution));

        Optional<String> result = processExecutionTxService.getDebugFileLocation(executionId);

        assertThat(result).isEmpty();

        verify(executionRepository).findById(executionId);
    }

    @Test
    void getProcessDeletionInfos() {
        ProcessExecutionEntity execution = new ProcessExecutionEntity();
        execution.setSteps(new ArrayList<>());
        when(executionRepository.findById(executionId)).thenReturn(Optional.of(execution));

        Optional<ProcessDeletionInfos> processDeletionInfos = processExecutionTxService.getProcessDeletionInfos(executionId);
        assertThat(processDeletionInfos).isPresent();
        verify(executionRepository).findById(executionId);
    }

    @Test
    void clearResourceReferences() {
        ProcessExecutionEntity execution = ProcessExecutionEntity.builder()
            .reportId(reportId)
            .debugFileLocation(debugFileLocation)
            .build();
        when(executionRepository.findById(executionId)).thenReturn(Optional.of(execution));

        processExecutionTxService.clearResourceReferences(executionId);

        assertThat(execution.getReportId()).isNull();
        assertThat(execution.getDebugFileLocation()).isNull();
        verify(executionRepository).findById(executionId);
        verify(executionRepository).save(execution);
    }

    @Test
    void deleteExecutionSteps() {
        ProcessExecutionEntity execution = ProcessExecutionEntity.builder()
            .steps(new ArrayList<>(List.of(
                ProcessExecutionStepEntity.builder().id(UUID.randomUUID()).build(),
                ProcessExecutionStepEntity.builder().id(UUID.randomUUID()).build()
            )))
            .build();
        when(executionRepository.findById(executionId)).thenReturn(Optional.of(execution));

        Optional<UUID> result = processExecutionTxService.deleteExecutionSteps(executionId);

        assertThat(result).contains(executionId);
        assertThat(execution.getSteps()).isEmpty();
        verify(executionRepository).findById(executionId);
        verify(executionRepository).save(execution);
    }

    @Test
    void deleteExpiredExecutionsShouldDeleteTerminalStatusOnlyAndReturnInfos() {
        Instant deleteBefore = Instant.now();
        UUID resultId = UUID.randomUUID();
        ProcessExecutionEntity executionWithTerminalStatus = ProcessExecutionEntity.builder()
            .id(UUID.randomUUID())
            .type(ProcessType.SECURITY_ANALYSIS.name())
            .reportId(reportId)
            .debugFileLocation("debug/file")
            .steps(new ArrayList<>(List.of(
                ProcessExecutionStepEntity.builder().id(UUID.randomUUID())
                    .resultId(resultId).resultType(ResultType.SECURITY_ANALYSIS).build())))
            .status(ProcessStatus.COMPLETED)
            .build();
        ProcessExecutionEntity executionWithOtherStatus = ProcessExecutionEntity.builder()
            .id(UUID.randomUUID())
            .reportId(UUID.randomUUID())
            .debugFileLocation("debug/file2")
            .steps(new ArrayList<>(List.of(
                ProcessExecutionStepEntity.builder().id(UUID.randomUUID())
                    .resultId(resultId).resultType(ResultType.LOADFLOW).build())))
            .status(ProcessStatus.RUNNING)
            .build();
        List<ProcessExecutionEntity> expired = List.of(executionWithTerminalStatus, executionWithOtherStatus);
        when(executionRepository.findAllByScheduledAtBeforeAndRetainedFalse(deleteBefore)).thenReturn(expired);

        List<ProcessDeletionInfos> result = processExecutionTxService.deleteExpiredExecutions(deleteBefore);

        assertThat(result).containsExactly(new ProcessDeletionInfos(ProcessType.SECURITY_ANALYSIS.name(), reportId,
            List.of(new ResultInfos(resultId, ResultType.SECURITY_ANALYSIS)), "debug/file"));
        verify(executionRepository).deleteAll(List.of(executionWithTerminalStatus));
    }

    @Test
    void deleteExpiredExecutionsShouldReturnEmptyWhenNoneExpired() {
        Instant deleteBefore = Instant.now();
        when(executionRepository.findAllByScheduledAtBeforeAndRetainedFalse(deleteBefore)).thenReturn(List.of());

        assertThat(processExecutionTxService.deleteExpiredExecutions(deleteBefore)).isEmpty();
        verify(executionRepository).deleteAll(List.of());
    }
}
