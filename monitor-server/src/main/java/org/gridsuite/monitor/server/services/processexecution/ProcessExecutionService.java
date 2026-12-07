/**
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.gridsuite.monitor.server.services.processexecution;

import com.powsybl.commons.PowsyblException;
import org.gridsuite.monitor.commons.types.messaging.ProcessExecutionStatusUpdate;
import org.gridsuite.monitor.commons.types.messaging.ProcessExecutionStep;
import org.gridsuite.monitor.commons.types.processexecution.ProcessExecution;
import org.gridsuite.monitor.commons.types.processexecution.ProcessExecutionTriggerType;
import org.gridsuite.monitor.commons.types.processexecution.ProcessStatus;
import org.gridsuite.monitor.commons.types.processexecution.ProcessType;
import org.gridsuite.monitor.commons.types.result.ResultInfos;
import org.gridsuite.monitor.server.clients.ReportRestClient;
import org.gridsuite.monitor.server.clients.S3RestClient;
import org.gridsuite.monitor.server.clients.UserIdentityRestClient;
import org.gridsuite.monitor.server.dto.report.MatchPosition;
import org.gridsuite.monitor.server.dto.report.Report;
import org.gridsuite.monitor.server.dto.report.ReportPage;
import org.gridsuite.monitor.server.dto.useridentity.UserIdentities;
import org.gridsuite.monitor.server.dto.useridentity.UserIdentity;
import org.gridsuite.monitor.server.messaging.NotificationService;
import org.gridsuite.monitor.server.services.result.ResultQueryParams;
import org.gridsuite.monitor.server.services.result.ResultService;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.gridsuite.monitor.commons.types.processexecution.UpdateProcessType.PROCESS_EXECUTION_STEPS_UPDATED;
import static org.gridsuite.monitor.commons.types.processexecution.UpdateProcessType.PROCESS_EXECUTION_UPDATED;

/**
 * @author Antoine Bouhours <antoine.bouhours at rte-france.com>
 */
@Service
public class ProcessExecutionService {

    private final ProcessExecutionTxService processExecutionTxService;
    private final NotificationService notificationService;
    private final ReportRestClient reportRestClient;
    private final ResultService resultService;
    private final S3RestClient s3RestClient;
    private final UserIdentityRestClient userIdentityRestClient;

    public ProcessExecutionService(ProcessExecutionTxService processExecutionTxService,
                                   NotificationService notificationService,
                                   ReportRestClient reportRestClient,
                                   ResultService resultService,
                                   S3RestClient s3RestClient,
                                   UserIdentityRestClient userIdentityRestClient) {
        this.processExecutionTxService = processExecutionTxService;
        this.notificationService = notificationService;
        this.reportRestClient = reportRestClient;
        this.resultService = resultService;
        this.s3RestClient = s3RestClient;
        this.userIdentityRestClient = userIdentityRestClient;
    }

    public Optional<UUID> executeProcess(
        UUID caseUuid,
        String userId,
        UUID processConfigId,
        boolean isDebug,
        ProcessExecutionTriggerType triggerType
    ) {
        UUID executionId = UUID.randomUUID();
        UUID reportId = UUID.randomUUID();

        Optional<ProcessCreationResult> result = processExecutionTxService.createExecution(
            caseUuid, userId, processConfigId, executionId, reportId, isDebug, triggerType
        );

        if (result.isEmpty()) {
            return Optional.empty();
        }

        notificationService.sendProcessRunMessage(
            caseUuid,
            result.get().processConfig(),
            executionId,
            reportId,
            result.get().debugLocationFile()
        );

        notificationService.sendProcessUpdatedMessage(PROCESS_EXECUTION_UPDATED, executionId, result.get().processConfig().processType());

        return Optional.of(executionId);
    }

    public void updateExecutionStatus(UUID executionId, ProcessType processType, ProcessExecutionStatusUpdate payload) {
        boolean wasExecutionUpdated = processExecutionTxService.updateExecution(executionId, payload);
        if (!wasExecutionUpdated) {
            return;
        }
        if (payload.getStatus() == ProcessStatus.CANCELED) {
            processExecutionTxService.getProcessDeletionInfos(executionId).ifPresent(this::cleanExecution);
            processExecutionTxService.deleteExecutionSteps(executionId);
            processExecutionTxService.clearResourceReferences(executionId);
        }
        notificationService.sendProcessUpdatedMessage(PROCESS_EXECUTION_UPDATED, executionId, processType);
    }

    public void failExecutionFromDeadLetter(UUID executionId, ProcessType processType, String failureMessage) {
        processExecutionTxService.failExecutionFromDeadLetter(executionId, failureMessage);
        notificationService.sendProcessUpdatedMessage(PROCESS_EXECUTION_UPDATED, executionId, processType);
    }

    public void updateStepStatus(UUID executionId, ProcessType processType, ProcessExecutionStep processExecutionStep) {
        processExecutionTxService.updateStepStatus(executionId, processExecutionStep);
        notificationService.sendProcessUpdatedMessage(PROCESS_EXECUTION_STEPS_UPDATED, executionId, processType);
    }

    public void updateStepsStatuses(UUID executionId, ProcessType processType, List<ProcessExecutionStep> processExecutionSteps) {
        processExecutionTxService.updateStepsStatuses(executionId, processExecutionSteps);
        notificationService.sendProcessUpdatedMessage(PROCESS_EXECUTION_STEPS_UPDATED, executionId, processType);
    }

    public ReportPage getLogs(UUID reportId, String messageFilter, Set<String> severityLevelsFilter, int page, int size) {
        return reportRestClient.getLogs(reportId, messageFilter, severityLevelsFilter, page, size);
    }

    public List<MatchPosition> getLogsSearch(UUID reportId, String messageFilter, Set<String> severityLevelsFilter, String searchTerm, int pageSize) {
        return reportRestClient.getLogsSearch(reportId, messageFilter, severityLevelsFilter, searchTerm, pageSize);
    }

    public Optional<Report> getReports(UUID executionId) {
        return processExecutionTxService.getReportId(executionId)
                .map(reportRestClient::getReport);
    }

    public Optional<Set<String>> getReportsSeverities(UUID executionId) {
        return processExecutionTxService.getReportId(executionId)
                .map(reportRestClient::getReportSeverities);
    }

    public Optional<String> getResults(UUID executionId, ResultQueryParams queryParams) {
        Optional<List<ResultInfos>> resultInfos = processExecutionTxService.getResultInfos(executionId);
        // Return only the first result until multi-result support is implemented
        return resultInfos.filter(results -> !results.isEmpty())
            .map(results -> resultService.getResult(results.getFirst(), queryParams));
    }

    public Optional<byte[]> exportResults(UUID executionId, ResultQueryParams queryParams, String csvTranslations) {
        Optional<List<ResultInfos>> resultInfos = processExecutionTxService.getResultInfos(executionId);
        // Return only the first result until multi-result support is implemented
        return resultInfos.filter(results -> !results.isEmpty())
            .map(results -> resultService.exportResult(results.getFirst(), queryParams, csvTranslations));
    }

    public Optional<byte[]> getDebugInfos(UUID executionId) {
        return processExecutionTxService.getDebugFileLocation(executionId)
            .filter(Objects::nonNull)
            .map(debugFileLocation -> {
                try {
                    return s3RestClient.downloadDirectoryAsZip(debugFileLocation);
                } catch (IOException e) {
                    throw new PowsyblException("An error occurred while downloading debug files", e);
                }
            });
    }

    private String getFullName(UserIdentities userIdentities, String userId) {
        UserIdentity identity = userIdentities != null && userIdentities.data() != null ? userIdentities.data().get(userId) : null;
        return identity == null ? userId : identity.firstName() + " " + identity.lastName();
    }

    public List<ProcessExecution> getProcessExecutions() {
        List<ProcessExecution> processExecutions = processExecutionTxService.getProcessExecutions();
        Set<String> userIds = processExecutions.stream().map(ProcessExecution::userId).collect(Collectors.toSet());
        UserIdentities userIdentities = userIdentityRestClient.getUserIdentities(new ArrayList<>(userIds));
        return processExecutions.stream().map(execution -> execution.withUserIdentity(getFullName(userIdentities, execution.userId()))).toList();
    }

    public Optional<ProcessStatus> getExecutionStatus(UUID executionId) {
        return processExecutionTxService.getExecution(executionId).map(ProcessExecution::status);
    }

    public Optional<ProcessExecution> getExecution(UUID executionId) {
        return processExecutionTxService.getExecution(executionId);
    }

    public Optional<ProcessExecution> getExecutionWithUserIdentity(UUID executionId) {
        Optional<ProcessExecution> processExecution = processExecutionTxService.getExecution(executionId);
        return processExecution.map(execution -> {
            UserIdentities userIdentities = userIdentityRestClient.getUserIdentities(List.of(execution.userId()));
            return execution.withUserIdentity(getFullName(userIdentities, execution.userId()));
        });
    }

    public Optional<UUID> updateExecutionRetained(UUID executionId, boolean retained) {
        return processExecutionTxService.updateExecutionRetained(executionId, retained)
            .map(execution -> {
                notificationService.sendProcessUpdatedMessage(
                    PROCESS_EXECUTION_UPDATED, execution.id(), ProcessType.valueOf(execution.type()));
                return execution.id();
            });
    }

    public Optional<List<ProcessExecutionStep>> getStepsInfos(UUID executionId) {
        return processExecutionTxService.getStepsInfos(executionId);
    }

    public Optional<UUID> deleteExecution(UUID executionId) {
        Optional<ProcessDeletionInfos> executionDeletionData = processExecutionTxService.deleteExecution(executionId);
        if (executionDeletionData.isPresent()) {
            cleanExecution(executionDeletionData.get());
            return Optional.of(executionId);
        }
        return Optional.empty();
    }

    private void cleanExecution(ProcessDeletionInfos deletionInfos) {
        deletionInfos.resultInfos().forEach(resultService::deleteResult);
        if (deletionInfos.reportId() != null) {
            reportRestClient.deleteReport(deletionInfos.reportId());
        }
        if (deletionInfos.debugLocationFile() != null) {
            s3RestClient.deleteDirectory(deletionInfos.debugLocationFile());
        }
    }

    public CancelProcessResult cancelProcess(UUID executionId) {
        ProcessExecution execution = processExecutionTxService.getExecution(executionId).orElse(null);

        if (execution == null) {
            return CancelProcessResult.NOT_FOUND;
        }

        ProcessStatus currentStatus = execution.status();
        return switch (currentStatus) {
            case SCHEDULED -> {
                ProcessType processType = ProcessType.valueOf(execution.type());
                updateExecutionStatus(executionId, processType,
                    new ProcessExecutionStatusUpdate(ProcessStatus.CANCELED, null, null, Instant.now()));
                notificationService.sendProcessCancelMessage(executionId);
                yield CancelProcessResult.CANCEL_REQUESTED;
            }
            case RUNNING -> {
                processExecutionTxService.updateExecutionStatus(executionId, ProcessStatus.CANCELING);
                notificationService.sendProcessCancelMessage(executionId);
                notificationService.sendProcessUpdatedMessage(PROCESS_EXECUTION_UPDATED, executionId, ProcessType.valueOf(execution.type()));
                yield CancelProcessResult.CANCEL_REQUESTED;
            }
            case CANCELED -> {
                // sanity check in case the status was updated but the worker is still running
                notificationService.sendProcessCancelMessage(executionId);
                yield CancelProcessResult.ALREADY_CANCELED;
            }
            case CANCELING -> {
                // sanity check in case the status was updated but the worker is still running
                notificationService.sendProcessCancelMessage(executionId);
                yield CancelProcessResult.ALREADY_CANCELING;
            }
            case COMPLETED, FAILED -> CancelProcessResult.NOT_CANCELLABLE;
        };
    }
}
