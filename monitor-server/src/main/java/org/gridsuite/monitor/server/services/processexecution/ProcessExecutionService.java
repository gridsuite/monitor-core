/**
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.gridsuite.monitor.server.services.processexecution;

import com.powsybl.commons.PowsyblException;
import lombok.extern.slf4j.Slf4j;
import org.gridsuite.monitor.commons.types.messaging.ProcessExecutionStatusUpdate;
import org.gridsuite.monitor.commons.types.messaging.ProcessExecutionStep;
import org.gridsuite.monitor.commons.types.processconfig.ModificationInfo;
import org.gridsuite.monitor.commons.types.processconfig.SecurityAnalysisConfig;
import org.gridsuite.monitor.commons.types.processexecution.ProcessExecution;
import org.gridsuite.monitor.commons.types.processexecution.ProcessExecutionTriggerType;
import org.gridsuite.monitor.commons.types.processexecution.ProcessStatus;
import org.gridsuite.monitor.commons.types.processexecution.ProcessType;
import org.gridsuite.monitor.commons.types.result.ResultInfos;
import org.gridsuite.monitor.commons.types.result.ResultType;
import org.gridsuite.monitor.server.clients.ExploreRestClient;
import org.gridsuite.monitor.server.clients.ReportRestClient;
import org.gridsuite.monitor.server.clients.S3RestClient;
import org.gridsuite.monitor.server.dto.processconfig.PersistedProcessConfig;
import org.gridsuite.monitor.server.dto.processexecution.UpdateExecutionRequest;
import org.gridsuite.monitor.server.dto.report.MatchPosition;
import org.gridsuite.monitor.server.dto.report.Report;
import org.gridsuite.monitor.server.dto.report.ReportPage;
import org.gridsuite.monitor.server.error.MonitorServerBusinessErrorCode;
import org.gridsuite.monitor.server.error.MonitorServerException;
import org.gridsuite.monitor.server.messaging.FrontendNotificationService;
import org.gridsuite.monitor.server.messaging.WorkerNotificationService;
import org.gridsuite.monitor.server.services.result.ResultQueryParams;
import org.gridsuite.monitor.server.services.result.ResultService;
import org.gridsuite.monitor.server.services.useridentity.UserIdentityService;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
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
@Slf4j
@Service
public class ProcessExecutionService {

    private static final String REMOTE_DELETION_ERROR_MESSAGE = "Failed to delete remote {}";

    private final ProcessExecutionTxService processExecutionTxService;
    private final FrontendNotificationService frontendNotificationService;
    private final WorkerNotificationService workerNotificationService;
    private final ExploreRestClient exploreRestClient;
    private final ReportRestClient reportRestClient;
    private final ResultService resultService;
    private final S3RestClient s3RestClient;
    private final UserIdentityService userIdentityService;

    public ProcessExecutionService(ProcessExecutionTxService processExecutionTxService,
                                   FrontendNotificationService frontendNotificationService,
                                   WorkerNotificationService workerNotificationService,
                                   ExploreRestClient exploreRestClient,
                                   ReportRestClient reportRestClient,
                                   ResultService resultService,
                                   S3RestClient s3RestClient,
                                   UserIdentityService userIdentityService) {
        this.processExecutionTxService = processExecutionTxService;
        this.frontendNotificationService = frontendNotificationService;
        this.workerNotificationService = workerNotificationService;
        this.exploreRestClient = exploreRestClient;
        this.reportRestClient = reportRestClient;
        this.resultService = resultService;
        this.s3RestClient = s3RestClient;
        this.userIdentityService = userIdentityService;
    }

    public Optional<UUID> executeProcess(
        UUID caseUuid,
        String caseName,
        String userId,
        UUID processConfigId,
        boolean isDebug,
        ProcessExecutionTriggerType triggerType
    ) {
        UUID executionId = UUID.randomUUID();
        UUID reportId = UUID.randomUUID();

        Optional<ProcessCreationResult> result = processExecutionTxService.createExecution(
            caseUuid, caseName, userId, processConfigId, executionId, reportId, isDebug, triggerType
        );

        if (result.isEmpty()) {
            return Optional.empty();
        }

        workerNotificationService.sendProcessRunMessage(
            caseUuid,
            result.get().processConfig(),
            executionId,
            reportId,
            result.get().debugLocationFile()
        );

        frontendNotificationService.sendProcessUpdatedMessage(PROCESS_EXECUTION_UPDATED, executionId, result.get().processConfig().processType());

        return Optional.of(executionId);
    }

    public void updateExecutionStatus(UUID executionId, ProcessType processType, ProcessExecutionStatusUpdate payload) {
        boolean wasExecutionUpdated = processExecutionTxService.updateExecution(executionId, payload);
        if (!wasExecutionUpdated) {
            return;
        }
        if (payload.getStatus() == ProcessStatus.CANCELED) {
            processExecutionTxService.getProcessDeletionInfos(executionId).ifPresent(infos -> cleanExecutions(List.of(infos)));
            processExecutionTxService.deleteExecutionSteps(executionId);
            processExecutionTxService.clearResourceReferences(executionId);
        }
        frontendNotificationService.sendProcessUpdatedMessage(PROCESS_EXECUTION_UPDATED, executionId, processType);
    }

    public void failExecutionFromDeadLetter(UUID executionId, ProcessType processType, String failureMessage) {
        processExecutionTxService.failExecutionFromDeadLetter(executionId, failureMessage);
        frontendNotificationService.sendProcessUpdatedMessage(PROCESS_EXECUTION_UPDATED, executionId, processType);
    }

    public void updateStepStatus(UUID executionId, ProcessType processType, ProcessExecutionStep processExecutionStep) {
        processExecutionTxService.updateStepStatus(executionId, processExecutionStep);
        frontendNotificationService.sendProcessUpdatedMessage(PROCESS_EXECUTION_STEPS_UPDATED, executionId, processType);
    }

    public void updateStepsStatuses(UUID executionId, ProcessType processType, List<ProcessExecutionStep> processExecutionSteps) {
        processExecutionTxService.updateStepsStatuses(executionId, processExecutionSteps);
        frontendNotificationService.sendProcessUpdatedMessage(PROCESS_EXECUTION_STEPS_UPDATED, executionId, processType);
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

    public List<ProcessExecution> getProcessExecutions() {
        List<ProcessExecution> processExecutions = processExecutionTxService.getProcessExecutions();
        Set<String> userIds = processExecutions.stream().map(ProcessExecution::userId).collect(Collectors.toSet());
        Map<String, String> fullNames = userIdentityService.getFullNames(userIds);
        return processExecutions.stream().map(execution -> execution.withUserIdentity(fullNames.get(execution.userId()))).toList();
    }

    public List<ProcessExecution> getAutomaticProcessExecutions() {
        return processExecutionTxService.getAutomaticProcessExecutions();
    }

    public Optional<ProcessStatus> getExecutionStatus(UUID executionId) {
        return processExecutionTxService.getExecution(executionId).map(ProcessExecution::status);
    }

    public Optional<ProcessExecution> getExecution(UUID executionId) {
        Optional<ProcessExecution> processExecution = processExecutionTxService.getExecution(executionId);
        return processExecution.map(execution -> execution.withUserIdentity(userIdentityService.getFullName(execution.userId())));
    }

    public Optional<UUID> updateExecution(UUID executionId, UpdateExecutionRequest request) {
        return processExecutionTxService.updateExecutionRetained(executionId, request.retained())
            .map(execution -> {
                frontendNotificationService.sendProcessUpdatedMessage(
                    PROCESS_EXECUTION_UPDATED, execution.id(), execution.type());
                return execution.id();
            });
    }

    public Optional<List<ProcessExecutionStep>> getStepsInfos(UUID executionId) {
        return processExecutionTxService.getStepsInfos(executionId);
    }

    public Optional<UUID> deleteExecution(UUID executionId) {
        Optional<ProcessDeletionInfos> executionDeletionData = processExecutionTxService.deleteExecution(executionId);
        if (executionDeletionData.isPresent()) {
            cleanExecutions(List.of(executionDeletionData.get()));
            frontendNotificationService.sendProcessUpdatedMessage(PROCESS_EXECUTION_UPDATED, null, executionDeletionData.get().type());
            return Optional.of(executionId);
        }
        return Optional.empty();
    }

    public int purgeExpiredExecutions(Instant deleteBeforeDate) {
        List<ProcessDeletionInfos> deletionInfos = processExecutionTxService.deleteExpiredExecutions(deleteBeforeDate);
        cleanExecutions(deletionInfos);
        return deletionInfos.size();
    }

    private void cleanExecutions(List<ProcessDeletionInfos> deletionInfos) {
        safeDelete(() -> deleteResults(deletionInfos), "results");
        safeDelete(() -> deleteReports(deletionInfos), "reports");
        safeDelete(() -> deleteDebugDirectories(deletionInfos), "debug directories");
    }

    @SuppressWarnings("checkstyle:IllegalCatch")
    // Catch Exception so a failure here doesn't prevent other resources from being deleted.
    private void safeDelete(Runnable deletion, String resourceType) {
        try {
            deletion.run();
        } catch (Exception e) {
            log.error(REMOTE_DELETION_ERROR_MESSAGE, resourceType, e);
        }
    }

    @SuppressWarnings("checkstyle:IllegalCatch")
    // Catch Exception so a failure here doesn't prevent other resources from being deleted.
    private void deleteResults(List<ProcessDeletionInfos> deletionInfos) {
        Map<ResultType, List<UUID>> resultsByType = deletionInfos.stream()
            .flatMap(infos -> infos.resultInfos().stream())
            .collect(Collectors.groupingBy(
                ResultInfos::resultType,
                Collectors.mapping(ResultInfos::resultUUID, Collectors.toList())
            ));

        resultsByType.forEach((type, uuids) -> {
            try {
                resultService.deleteResults(type, uuids);
            } catch (Exception e) {
                log.error(REMOTE_DELETION_ERROR_MESSAGE, "results of type " + type, e);
            }
        });
    }

    private void deleteReports(List<ProcessDeletionInfos> deletionInfos) {
        List<UUID> reportIds = deletionInfos.stream()
            .map(ProcessDeletionInfos::reportId)
            .filter(Objects::nonNull)
            .toList();

        if (!reportIds.isEmpty()) {
            reportRestClient.deleteReports(reportIds);
        }
    }

    private void deleteDebugDirectories(List<ProcessDeletionInfos> deletionInfos) {
        List<String> debugLocations = deletionInfos.stream()
            .map(ProcessDeletionInfos::debugLocationFile)
            .filter(Objects::nonNull)
            .toList();

        if (!debugLocations.isEmpty()) {
            s3RestClient.deleteDirectories(debugLocations);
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
                updateExecutionStatus(executionId, execution.type(),
                    new ProcessExecutionStatusUpdate(ProcessStatus.CANCELED, null, null, Instant.now()));
                workerNotificationService.sendProcessCancelMessage(executionId);
                yield CancelProcessResult.CANCEL_REQUESTED;
            }
            case RUNNING -> {
                processExecutionTxService.updateExecutionStatus(executionId, ProcessStatus.CANCELING);
                workerNotificationService.sendProcessCancelMessage(executionId);
                frontendNotificationService.sendProcessUpdatedMessage(PROCESS_EXECUTION_UPDATED, executionId, execution.type());
                yield CancelProcessResult.CANCEL_REQUESTED;
            }
            case CANCELED -> {
                // sanity check in case the status was updated but the worker is still running
                workerNotificationService.sendProcessCancelMessage(executionId);
                yield CancelProcessResult.ALREADY_CANCELED;
            }
            case CANCELING -> {
                // sanity check in case the status was updated but the worker is still running
                workerNotificationService.sendProcessCancelMessage(executionId);
                yield CancelProcessResult.ALREADY_CANCELING;
            }
            case COMPLETED, FAILED -> CancelProcessResult.NOT_CANCELLABLE;
        };
    }

    public Optional<UUID> createContingencyStudy(UUID executionId, UUID parentFolderId, String studyName) {
        Optional<ProcessExecution> processExecution = processExecutionTxService.getExecution(executionId);
        if (processExecution.isPresent()) {
            UUID caseUuid = processExecution.get().caseUuid();
            UUID processConfigId = processExecution.get().processConfigId();
            Optional<PersistedProcessConfig> persistedProcessConfigOpt = processExecutionTxService.getProcessConfig(processConfigId);
            if (persistedProcessConfigOpt.isEmpty()) {
                throw new MonitorServerException(MonitorServerBusinessErrorCode.PROCESS_CONFIG_NOT_FOUND, "Process config not found for the execution");
            }
            if (persistedProcessConfigOpt.get().processConfig().processType() != ProcessType.SECURITY_ANALYSIS) {
                throw new MonitorServerException(MonitorServerBusinessErrorCode.PROCESS_CONFIG_BAD_TYPE, "Process config type must be : " + ProcessType.SECURITY_ANALYSIS);
            }
            SecurityAnalysisConfig securityAnalysisConfig = (SecurityAnalysisConfig) persistedProcessConfigOpt.get().processConfig();
            List<ModificationInfo> modificationInfos = securityAnalysisConfig.modifications();
            UUID loadflowParametersUuid = securityAnalysisConfig.loadflowParametersUuid();
            return Optional.of(exploreRestClient.createStudy(studyName, caseUuid, loadflowParametersUuid, parentFolderId, modificationInfos));

        }
        return Optional.empty();
    }
}
