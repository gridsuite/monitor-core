/**
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.gridsuite.monitor.server.controllers;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.gridsuite.monitor.commons.types.messaging.ProcessExecutionStep;
import org.gridsuite.monitor.commons.types.processexecution.ProcessExecution;
import org.gridsuite.monitor.commons.types.processexecution.ProcessExecutionTriggerType;
import org.gridsuite.monitor.commons.types.processexecution.ProcessStatus;
import org.gridsuite.monitor.server.dto.processexecution.CsvExportRequest;
import org.gridsuite.monitor.server.dto.processexecution.UpdateExecutionRequest;
import org.gridsuite.monitor.server.dto.report.MatchPosition;
import org.gridsuite.monitor.server.dto.report.Report;
import org.gridsuite.monitor.server.dto.report.ReportPage;
import org.gridsuite.monitor.server.services.processexecution.ProcessExecutionService;
import org.gridsuite.monitor.server.services.result.ResultQueryParams;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * @author Antoine Bouhours <antoine.bouhours at rte-france.com>
 */
@RestController
@RequestMapping(value = "/" + MonitorApi.API_VERSION + "/")
@Tag(name = "Process execution")
public class ProcessExecutionController {

    private final ProcessExecutionService processExecutionService;

    public ProcessExecutionController(ProcessExecutionService processExecutionService) {
        this.processExecutionService = processExecutionService;
    }

    @PostMapping("/execute")
    @Operation(summary = "Execute a process")
    @ApiResponses(value = {@ApiResponse(responseCode = "200", description = "The process execution has been started"),
                           @ApiResponse(responseCode = "404", description = "Process config was not found")})
    @PreAuthorize("@authorizationService.canRead(#caseUuid) and @authorizationService.canRead(#processConfigUuid)")
    public ResponseEntity<UUID> executeProcess(
            @Parameter(description = "Case uuid") @RequestParam(name = "caseUuid") UUID caseUuid,
            @Parameter(description = "Case name") @RequestParam(name = "caseName") String caseName,
            @Parameter(description = "Process config uuid") @RequestParam(name = "processConfigUuid") UUID processConfigUuid,
            @RequestParam(required = false, defaultValue = "false") boolean isDebug) {
        Optional<UUID> executionId = processExecutionService.executeProcess(
            caseUuid, caseName, SecurityContextHolder.getContext().getAuthentication().getName(), processConfigUuid, isDebug, ProcessExecutionTriggerType.MANUAL
        );
        return executionId.map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PostMapping("/executions/{executionId}/cancel")
    @Operation(summary = "Cancel a process")
    @ApiResponses(value = {@ApiResponse(responseCode = "200", description = "The process cancellation has been requested"),
                           @ApiResponse(responseCode = "204", description = "Process is already canceled or canceling"),
                           @ApiResponse(responseCode = "404", description = "Process execution was not found"),
                           @ApiResponse(responseCode = "409", description = "Process execution is completed or failed")})
    @PreAuthorize("true")
    public ResponseEntity<Void> cancelProcess(
            @Parameter(description = "Execution UUID") @PathVariable UUID executionId) {
        return switch (processExecutionService.cancelProcess(executionId)) {
            case CANCEL_REQUESTED -> ResponseEntity.ok().build();
            case ALREADY_CANCELED, ALREADY_CANCELING -> ResponseEntity.noContent().build();
            case NOT_FOUND -> ResponseEntity.notFound().build();
            case NOT_CANCELLABLE -> ResponseEntity.status(HttpStatus.CONFLICT).build();
        };
    }

    @GetMapping("/executions/{executionId}/logs")
    @Operation(summary = "Get logs for an execution")
    @ApiResponses(value = {@ApiResponse(responseCode = "200", description = "The execution logs")})
    @PreAuthorize("true")
    public ResponseEntity<ReportPage> getExecutionLogs(
            @Parameter(description = "Execution UUID") @PathVariable UUID executionId,
            @Parameter(description = "Report UUID") @RequestParam UUID reportId,
            @Parameter(description = "Filter on message. Will only return elements containing the filter message in them.") @RequestParam(required = false) String messageFilter,
            @Parameter(description = "Filter on severity levels") @RequestParam(required = false) Set<String> severityLevelsFilter,
            @RequestParam(required = false, defaultValue = "0") int page,
            @RequestParam(required = false, defaultValue = "0") int size) {
        ReportPage reports = processExecutionService.getLogs(reportId, messageFilter, severityLevelsFilter, page, size);
        return ResponseEntity.ok(reports);
    }

    @GetMapping("/executions/{executionId}/logs/search")
    @Operation(summary = "Get the positions of the search term matches in the logs")
    @ApiResponses(value = {@ApiResponse(responseCode = "200", description = "Get the positions of the search term matches in the logs"),
                           @ApiResponse(responseCode = "404", description = "report id was not found")})
    @PreAuthorize("true")
    public ResponseEntity<List<MatchPosition>> getExecutionLogsSearch(
            @Parameter(description = "Execution UUID") @PathVariable UUID executionId,
            @Parameter(description = "Report UUID") @RequestParam UUID reportId,
            @Parameter(description = "Filter on message. Will only return elements containing the filter message in them.") @RequestParam(required = false) String messageFilter,
            @Parameter(description = "Filter on severity levels") @RequestParam(required = false) Set<String> severityLevelsFilter,
            @Parameter(description = "The search term to look for in the logs") @RequestParam(name = "searchTerm") String searchTerm,
            @Parameter(description = "The page size for the search results") @RequestParam(name = "pageSize") int pageSize) {
        List<MatchPosition> reportsMatchPosition = processExecutionService.getLogsSearch(reportId, messageFilter, severityLevelsFilter, searchTerm, pageSize);
        return ResponseEntity.ok(reportsMatchPosition);
    }

    @GetMapping("/executions/{executionId}/reports")
    @Operation(summary = "Get reports for an execution")
    @ApiResponses(value = {@ApiResponse(responseCode = "200", description = "The execution reports"),
                           @ApiResponse(responseCode = "404", description = "execution id was not found")})
    @PreAuthorize("true")
    public ResponseEntity<Report> getExecutionReports(@Parameter(description = "Execution UUID") @PathVariable UUID executionId) {
        Optional<Report> reports = processExecutionService.getReports(executionId);
        return reports.map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.notFound().build());
    }

    @GetMapping("/executions/{executionId}/reports/aggregated-severities")
    @Operation(summary = "Get reports severities for an execution")
    @ApiResponses(value = {@ApiResponse(responseCode = "200", description = "The execution reports' severities"),
                           @ApiResponse(responseCode = "404", description = "execution id was not found")})
    @PreAuthorize("true")
    public ResponseEntity<Set<String>> getExecutionReportsSeverities(@Parameter(description = "Execution UUID") @PathVariable UUID executionId) {
        Optional<Set<String>> reports = processExecutionService.getReportsSeverities(executionId);
        return reports.map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.notFound().build());
    }

    @GetMapping(value = "/executions/{executionId}/results", produces = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Get results for an execution")
    @ApiResponses(value = {@ApiResponse(responseCode = "200", description = "The execution results"),
                           @ApiResponse(responseCode = "404", description = "execution id was not found")})
    @PreAuthorize("true")
    public ResponseEntity<String> getExecutionResults(
            @Parameter(description = "Execution UUID") @PathVariable UUID executionId,
            @RequestParam(required = false) String resultType,
            @ParameterObject Pageable pageable,
            @RequestParam(required = false) String filters) {
        ResultQueryParams queryParams = new ResultQueryParams(resultType, pageable, filters);
        Optional<String> results = processExecutionService.getResults(executionId, queryParams);
        return results.map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PostMapping(value = "/executions/{executionId}/results/csv",
        consumes = MediaType.APPLICATION_JSON_VALUE,
        produces = MediaType.APPLICATION_OCTET_STREAM_VALUE)
    @Operation(summary = "Export execution results as CSV")
    @ApiResponses(value = {
        @ApiResponse(responseCode = "200", description = "CSV export",
            content = @Content(
                mediaType = MediaType.APPLICATION_OCTET_STREAM_VALUE,
                schema = @Schema(type = "string", format = "binary"))),
        @ApiResponse(responseCode = "204", description = "No result found")})
    @PreAuthorize("true")
    public ResponseEntity<byte[]> exportExecutionResultsCsv(
            @Parameter(description = "Execution UUID") @PathVariable UUID executionId,
            @RequestParam String resultType,
            @ParameterObject Pageable pageable,
            @RequestParam(required = false) String filters,
            @RequestBody CsvExportRequest csvTranslations) {
        ResultQueryParams queryParams = new ResultQueryParams(resultType, pageable, filters);
        return processExecutionService.exportResults(executionId, queryParams, new ObjectMapper().valueToTree(csvTranslations).toString())
            .map(bytes -> ResponseEntity.ok().body(bytes))
            .orElseGet(() -> ResponseEntity.status(HttpStatus.NO_CONTENT).build());
    }

    @GetMapping("/executions")
    @Operation(summary = "Get process executions")
    @ApiResponses(value = {@ApiResponse(responseCode = "200", description = "The process executions")})
    @PreAuthorize("true")
    public ResponseEntity<List<ProcessExecution>> getProcessExecutions() {
        return ResponseEntity.ok(processExecutionService.getProcessExecutions());
    }

    @GetMapping("/automatic-executions")
    @Operation(summary = "Get the last automatic process executions")
    @ApiResponses(value = {@ApiResponse(responseCode = "200", description = "The last process executions automatically launched")})
    @PreAuthorize("true")
    public ResponseEntity<List<ProcessExecution>> getAutomaticProcessExecutions() {
        return ResponseEntity.ok(processExecutionService.getAutomaticProcessExecutions());
    }

    @GetMapping("/executions/{executionId}")
    @Operation(summary = "Get an execution")
    @ApiResponses(value = {@ApiResponse(responseCode = "200", description = "The process execution"),
                           @ApiResponse(responseCode = "404", description = "execution id was not found")})
    @PreAuthorize("true")
    public ResponseEntity<ProcessExecution> getExecution(@Parameter(description = "Execution UUID") @PathVariable UUID executionId) {
        Optional<ProcessExecution> execution = processExecutionService.getExecution(executionId);
        return execution.map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PutMapping(value = "/executions/{executionId}", consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Update an execution")
    @ApiResponses(value = {
        @ApiResponse(responseCode = "200", description = "Execution was updated"),
        @ApiResponse(responseCode = "404", description = "execution id was not found")})
    @PreAuthorize("true")
    public ResponseEntity<Void> updateExecution(
            @Parameter(description = "Execution UUID") @PathVariable UUID executionId,
            @RequestBody UpdateExecutionRequest request) {
        Optional<UUID> updatedExecutionId = processExecutionService.updateExecution(executionId, request);
        return updatedExecutionId.isPresent() ? ResponseEntity.ok().build() : ResponseEntity.notFound().build();
    }

    @GetMapping("/executions/{executionId}/step-infos")
    @Operation(summary = "Get execution steps statuses")
    @ApiResponses(value = {
        @ApiResponse(responseCode = "200", description = "The execution steps statuses"),
        @ApiResponse(responseCode = "404", description = "execution id was not found")})
    @PreAuthorize("true")
    public ResponseEntity<List<ProcessExecutionStep>> getStepsInfos(@Parameter(description = "Execution UUID") @PathVariable UUID executionId) {
        return processExecutionService.getStepsInfos(executionId).map(list -> ResponseEntity.ok().body(list))
            .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @GetMapping("/executions/{executionId}/debug-infos")
    @Operation(summary = "Get execution debug file")
    @ApiResponses(value = {
        @ApiResponse(responseCode = "200", description = "Debug file downloaded"),
        @ApiResponse(responseCode = "404", description = "execution id was not found")})
    @PreAuthorize("true")
    public ResponseEntity<byte[]> getDebugInfos(@Parameter(description = "Execution UUID") @PathVariable UUID executionId) {
        return processExecutionService.getDebugInfos(executionId)
            .map(bytes -> ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                    "attachment; filename=\"archive.zip\"")
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .contentLength(bytes.length)
                .body(bytes))
            .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @DeleteMapping("/executions/{executionId}")
    @Operation(summary = "Delete an execution")
    @ApiResponses(value = {@ApiResponse(responseCode = "200", description = "Execution was deleted"),
                           @ApiResponse(responseCode = "404", description = "execution id was not found"),
                           @ApiResponse(responseCode = "409", description = "Execution is not in a terminal state")})
    @PreAuthorize("true")
    public ResponseEntity<Void> deleteExecution(@PathVariable UUID executionId) {
        ProcessStatus status = processExecutionService.getExecutionStatus(executionId).orElse(null);

        if (status == null) {
            return ResponseEntity.notFound().build();
        }
        if (!status.isTerminal()) {
            return ResponseEntity.status(HttpStatus.CONFLICT).build();
        }

        Optional<UUID> deletedExecutionId = processExecutionService.deleteExecution(executionId);
        return deletedExecutionId.isPresent() ? ResponseEntity.ok().build() : ResponseEntity.notFound().build();
    }

    @PostMapping("/executions/{executionId}/contingency-study-requests")
    @Operation(summary = "Create a study from a security analysis execution id")
    @ApiResponses(value = {@ApiResponse(responseCode = "200", description = "The study has been created"),
        @ApiResponse(responseCode = "404", description = "Process execution or process config was not found"),
        @ApiResponse(responseCode = "400", description = "Process execution is not a security analysis execution")})
    @PreAuthorize("@authorizationService.canWrite(#parentFolderId)")
    public ResponseEntity<UUID> createContingencyStudy(
        @Parameter(description = "Execution UUID") @PathVariable UUID executionId,
        @Parameter(description = "Parent folder uuid") @RequestParam(name = "parentFolderId") UUID parentFolderId,
        @Parameter(description = "Study name") @RequestParam(name = "studyName") String studyName) {
        Optional<UUID> studyUuid = processExecutionService.createContingencyStudy(
            executionId, parentFolderId, studyName);
        return studyUuid.map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.notFound().build());
    }
}
