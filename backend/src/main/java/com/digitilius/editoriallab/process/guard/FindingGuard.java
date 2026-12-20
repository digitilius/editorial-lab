// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process.guard;

import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.CheckRun;
import com.digitilius.editoriallab.entity.CheckRunStatus;
import com.digitilius.editoriallab.entity.Finding;
import com.digitilius.editoriallab.entity.FindingStatus;
import com.digitilius.editoriallab.process.WaveCompletionService;
import io.jmix.core.DataManager;
import io.jmix.core.FetchPlan;
import io.jmix.core.security.SystemAuthenticator;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * Evaluates whether a guarded transition is blocked by open findings, failed/outdated runs, or an
 * active check wave on the article's current text version.
 *
 * <p>Open findings are those with {@link FindingStatus#isOpen()} at article scope. Findings that no
 * longer apply to the current version are marked {@link FindingStatus#OUTDATED} by
 * {@code FindingReanchorService}, so the guard does not replicate {@code FindingsApiService}
 * anchor/version inclusion rules.
 *
 * <p>Wave blocking applies only while the wave has {@code QUEUED} or {@code RUNNING} runs on the
 * current version ({@link WaveCompletionService#hasActiveWaveRuns}). An empty wave does not block:
 * close-meaning and ready are offered in the UI only while the matching engine user task
 * ({@code tReview} / {@code tVerify}) is active, which the process reaches only after the
 * {@code checks.enqueue} job for that wave has completed (runs exist before the job finishes).
 *
 * <p>Runs entirely inside {@link SystemAuthenticator#withSystem} so row-level isolation on
 * findings and runs does not hide data from the guard; caller authorization stays in action services.
 */
@Service
public class FindingGuard {

    private static final List<Integer> OPEN_FINDING_STATUS_IDS = List.of(
            FindingStatus.OPEN.getId(), FindingStatus.IN_PROGRESS.getId());

    private final DataManager dataManager;
    private final SystemAuthenticator systemAuthenticator;
    private final WaveCompletionService waveCompletionService;

    public FindingGuard(
            DataManager dataManager,
            SystemAuthenticator systemAuthenticator,
            WaveCompletionService waveCompletionService) {
        this.dataManager = dataManager;
        this.systemAuthenticator = systemAuthenticator;
        this.waveCompletionService = waveCompletionService;
    }

    public GuardResult evaluate(UUID articleId, GuardedTransition transition) {
        return systemAuthenticator.withSystem(() -> evaluateInternal(articleId, transition));
    }

    private GuardResult evaluateInternal(UUID articleId, GuardedTransition transition) {
        TransitionRules.TransitionSpec spec = TransitionRules.spec(transition);
        if (transition == GuardedTransition.PUBLISH) {
            return GuardResult.empty();
        }

        Article article = dataManager.load(Article.class)
                .id(articleId)
                .fetchPlan(fetchPlanBuilder -> fetchPlanBuilder.add("currentVersion", FetchPlan.INSTANCE_NAME))
                .optional()
                .orElse(null);
        if (article == null || article.getCurrentVersion() == null) {
            return GuardResult.empty();
        }
        UUID textVersionId = article.getCurrentVersion().getId();

        List<Blocker> blockers = new ArrayList<>();

        if (spec.checksFindings()) {
            List<Finding> openFindings = dataManager.load(Finding.class)
                    .query(
                            "select f from editlab_Finding f where f.article.id = :articleId "
                                    + "and f.status in :openStatuses")
                    .parameter("articleId", articleId)
                    .parameter("openStatuses", OPEN_FINDING_STATUS_IDS)
                    .list();
            for (Finding finding : openFindings) {
                if (TransitionRules.isFindingBlocking(transition, finding)) {
                    blockers.add(new Blocker(
                            BlockerKind.FINDING, finding.getId(), BlockerTitles.forFinding(finding)));
                }
            }
        }

        if (spec.checksRuns()) {
            List<CheckRun> blockingRuns = dataManager.load(CheckRun.class)
                    .query(
                            "select r from editlab_CheckRun r where r.article.id = :articleId "
                                    + "and r.textVersion.id = :textVersionId "
                                    + "and r.status in (:failed, :outdated)")
                    .parameter("articleId", articleId)
                    .parameter("textVersionId", textVersionId)
                    .parameter("failed", CheckRunStatus.FAILED.getId())
                    .parameter("outdated", CheckRunStatus.OUTDATED.getId())
                    .list();
            for (CheckRun run : blockingRuns) {
                if (TransitionRules.isRunBlocking(transition, run)) {
                    blockers.add(new Blocker(
                            BlockerKind.RUN, run.getId(), BlockerTitles.forRun(run)));
                }
            }
        }

        if (spec.checksWave()
                && waveCompletionService.hasActiveWaveRuns(articleId, textVersionId, spec.wave())) {
            blockers.add(new Blocker(
                    BlockerKind.OTHER, null, BlockerTitles.forUnfinishedWave(spec.wave())));
        }

        boolean overridable = spec.overrideAllowed() && !blockers.isEmpty();
        return new GuardResult(List.copyOf(blockers), overridable);
    }
}