// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.engine;

import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.CheckRun;
import com.digitilius.editoriallab.entity.CheckRunStatus;
import com.digitilius.editoriallab.checks.registry.CheckBlockRegistry;
import com.digitilius.editoriallab.entity.CheckType;
import com.digitilius.editoriallab.entity.EventType;
import com.digitilius.editoriallab.process.WaveCompletionService;
import com.digitilius.editoriallab.service.EventLog;
import io.jmix.core.DataManager;
import io.jmix.core.FetchPlan;
import io.jmix.core.TimeSource;
import jakarta.persistence.LockModeType;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.node.ObjectNode;

@Service("editlab_CheckRunLifecycle")
public class CheckRunLifecycle {

    public enum PrepareOutcome {
        MISSING,
        SKIP,
        CONTINUE
    }

    public record PrepareResult(PrepareOutcome outcome, CheckRun run) {}

    private final DataManager dataManager;
    private final CheckRunReportService reportService;
    private final FindingWriter findingWriter;
    private final TimeSource timeSource;
    private final WaveCompletionService waveCompletionService;

    public CheckRunLifecycle(
            DataManager dataManager,
            CheckRunReportService reportService,
            FindingWriter findingWriter,
            TimeSource timeSource,
            WaveCompletionService waveCompletionService) {
        this.dataManager = dataManager;
        this.reportService = reportService;
        this.findingWriter = findingWriter;
        this.timeSource = timeSource;
        this.waveCompletionService = waveCompletionService;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public PrepareResult prepareBlockExecution(UUID runId, EventLog eventLog) {
        CheckRun run = lockCheckRun(runId);
        if (run == null) {
            return new PrepareResult(PrepareOutcome.MISSING, null);
        }
        CheckRunStatus status = run.getStatus();
        if (status == CheckRunStatus.FAILED || status == CheckRunStatus.OUTDATED) {
            return new PrepareResult(PrepareOutcome.SKIP, run);
        }
        OffsetDateTime now = timeSource.now().toOffsetDateTime();
        if (status == CheckRunStatus.QUEUED) {
            run.setStatus(CheckRunStatus.RUNNING);
            run.setStartedAt(now);
            dataManager.save(run);
            emitRunStarted(run, eventLog);
        }
        return new PrepareResult(PrepareOutcome.CONTINUE, run);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true)
    public CheckRunStatus currentStatus(UUID runId) {
        return dataManager.load(CheckRun.class)
                .id(runId)
                .optional()
                .map(CheckRun::getStatus)
                .orElse(null);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true)
    public List<String> expectedBlockDescriptorIds(UUID runId, CheckBlockRegistry registry) {
        CheckRun run = dataManager.load(CheckRun.class).id(runId).optional().orElse(null);
        if (run == null) {
            return List.of();
        }
        return CheckRunScheduling.scheduledBlockDescriptorIds(
                run.getCheckType(), run.getScope(), CheckRunScheduling.changedBlockIds(run), registry);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void completeBlockSuccess(
            UUID runId,
            String blockDescriptorId,
            BlockResultValidator.ValidatedBlockOutput output,
            List<String> expectedBlockIds,
            EventLog eventLog) {
        CheckRun run = lockCheckRun(runId);
        if (run == null) {
            return;
        }
        if (run.getStatus() == CheckRunStatus.FAILED || run.getStatus() == CheckRunStatus.OUTDATED) {
            return;
        }

        ObjectNode report = reportService.parseReport(run.getReport());
        List<UUID> previousIds = reportService.findingIds(report, blockDescriptorId);
        findingWriter.deleteFindingsByIds(previousIds);

        List<UUID> newFindingIds =
                findingWriter.persistFindings(run, run.getTextVersion(), output.findings());

        run.setReport(reportService.mergeBlockSuccess(
                report, blockDescriptorId, newFindingIds, output.metrics(), output.blockReport()));
        applyFinalizeIfReady(run, expectedBlockIds, eventLog);
        dataManager.save(run);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void completeBlockFailure(
            UUID runId,
            String blockDescriptorId,
            String error,
            Map<String, Number> metrics,
            List<String> expectedBlockIds,
            EventLog eventLog) {
        CheckRun run = lockCheckRun(runId);
        if (run == null) {
            return;
        }
        if (run.getStatus() == CheckRunStatus.FAILED || run.getStatus() == CheckRunStatus.OUTDATED) {
            return;
        }

        ObjectNode report = reportService.parseReport(run.getReport());
        findingWriter.deleteFindingsByIds(reportService.findingIds(report, blockDescriptorId));

        run.setReport(reportService.mergeBlockFailed(report, blockDescriptorId, error, metrics));
        applyFinalizeIfReady(run, expectedBlockIds, eventLog);
        dataManager.save(run);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void completeBlockSkipped(
            UUID runId,
            String blockDescriptorId,
            String blockStatus,
            List<String> expectedBlockIds,
            EventLog eventLog) {
        CheckRun run = lockCheckRun(runId);
        if (run == null) {
            return;
        }
        if (run.getStatus() == CheckRunStatus.FAILED || run.getStatus() == CheckRunStatus.OUTDATED) {
            return;
        }

        ObjectNode report = reportService.parseReport(run.getReport());
        findingWriter.deleteFindingsByIds(reportService.findingIds(report, blockDescriptorId));

        run.setReport(reportService.mergeBlockSkipped(report, blockDescriptorId, blockStatus));
        applyFinalizeIfReady(run, expectedBlockIds, eventLog);
        dataManager.save(run);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markRunFailedQuota(UUID runId, String message, EventLog eventLog) {
        markRunFailed(runId, message, eventLog);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markRunFailed(UUID runId, String message, EventLog eventLog) {
        CheckRun run = lockCheckRun(runId);
        if (run == null) {
            return;
        }
        if (run.getStatus() == CheckRunStatus.FAILED
                || run.getStatus() == CheckRunStatus.DONE
                || run.getStatus() == CheckRunStatus.OUTDATED) {
            return;
        }
        OffsetDateTime now = timeSource.now().toOffsetDateTime();
        run.setStatus(CheckRunStatus.FAILED);
        run.setError(message);
        run.setFinishedAt(now);
        dataManager.save(run);
        emitRunFailed(run, message, eventLog);
        onRunTerminal(run);
    }

    private void applyFinalizeIfReady(CheckRun run, List<String> expectedBlockIds, EventLog eventLog) {
        if (run.getStatus() != CheckRunStatus.RUNNING) {
            return;
        }
        ObjectNode report = reportService.parseReport(run.getReport());
        if (!reportService.allTerminal(report, expectedBlockIds)) {
            return;
        }
        OffsetDateTime now = timeSource.now().toOffsetDateTime();
        boolean anyOk = reportService.anyOk(report, expectedBlockIds);
        boolean anyFailed = reportService.anyFailed(report, expectedBlockIds);
        run.setFinishedAt(now);
        if (anyOk || !anyFailed) {
            run.setStatus(CheckRunStatus.DONE);
            emitRunFinished(run, eventLog);
        } else {
            String error = "All check blocks failed";
            run.setStatus(CheckRunStatus.FAILED);
            run.setError(error);
            emitRunFailed(run, error, eventLog);
        }
        onRunTerminal(run);
    }

    private void onRunTerminal(CheckRun run) {
        Integer wave = run.getWave();
        if (wave == null) {
            return;
        }
        waveCompletionService.scheduleNotifyIfFinishedAfterCommit(run.getArticle().getId(), wave);
    }

    private CheckRun lockCheckRun(UUID runId) {
        return dataManager.load(CheckRun.class)
                .id(runId)
                .lockMode(LockModeType.PESSIMISTIC_WRITE)
                .fetchPlan(fetchPlanBuilder -> fetchPlanBuilder
                        .addFetchPlan(FetchPlan.BASE)
                        .add("article", FetchPlan.INSTANCE_NAME)
                        .add("office", FetchPlan.INSTANCE_NAME)
                        .add("textVersion", FetchPlan.INSTANCE_NAME)
                        .add("initiator", FetchPlan.INSTANCE_NAME))
                .optional()
                .orElse(null);
    }

    private void emitRunStarted(CheckRun run, EventLog eventLog) {
        Article article = run.getArticle();
        eventLog.append(
                EventType.RUN_STARTED,
                run.getOffice(),
                article,
                null,
                "CheckRun",
                run.getId(),
                runPayload(run));
    }

    private void emitRunFinished(CheckRun run, EventLog eventLog) {
        Article article = run.getArticle();
        eventLog.append(
                EventType.RUN_FINISHED,
                run.getOffice(),
                article,
                null,
                "CheckRun",
                run.getId(),
                runPayload(run));
    }

    private void emitRunFailed(CheckRun run, String error, EventLog eventLog) {
        Article article = run.getArticle();
        Map<String, Object> payload = new LinkedHashMap<>(runPayload(run));
        payload.put("error", error);
        eventLog.append(
                EventType.RUN_FAILED,
                run.getOffice(),
                article,
                null,
                "CheckRun",
                run.getId(),
                payload);
    }

    private static Map<String, Object> runPayload(CheckRun run) {
        CheckType checkType = run.getCheckType();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("checkType", checkType == null ? null : checkType.getId());
        payload.put("runId", run.getId());
        return payload;
    }
}