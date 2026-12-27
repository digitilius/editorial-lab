// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.CheckRunStatus;
import io.jmix.core.DataManager;
import io.jmix.core.FetchPlan;
import io.jmix.core.security.SystemAuthenticator;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Service
public class WaveCompletionService {

    private static final Logger log = LoggerFactory.getLogger(WaveCompletionService.class);

    private final DataManager dataManager;
    private final EngineClient engineClient;
    private final EngineProperties engineProperties;
    private final SystemAuthenticator systemAuthenticator;

    public WaveCompletionService(
            DataManager dataManager,
            EngineClient engineClient,
            EngineProperties engineProperties,
            SystemAuthenticator systemAuthenticator) {
        this.dataManager = dataManager;
        this.engineClient = engineClient;
        this.engineProperties = engineProperties;
        this.systemAuthenticator = systemAuthenticator;
    }

    public boolean isWaveFinished(UUID articleId, int wave) {
        return systemAuthenticator.withSystem(() -> {
            Article article = dataManager.load(Article.class)
                    .id(articleId)
                    .fetchPlan(fetchPlanBuilder -> fetchPlanBuilder.add("currentVersion", FetchPlan.INSTANCE_NAME))
                    .optional()
                    .orElse(null);
            if (article == null || article.getCurrentVersion() == null) {
                return false;
            }
            UUID textVersionId = article.getCurrentVersion().getId();
            return !hasActiveWaveRuns(articleId, textVersionId, wave);
        });
    }

    /**
     * Whether the wave on the given text version has at least one {@link CheckRunStatus#QUEUED} or
     * {@link CheckRunStatus#RUNNING} run. Runs with {@code wave == null} (self-check) are excluded.
     */
    public boolean hasActiveWaveRuns(UUID articleId, UUID textVersionId, int wave) {
        return systemAuthenticator.withSystem(() -> dataManager.loadValue(
                        "select r.id from editlab_CheckRun r "
                                + "where r.article.id = :articleId "
                                + "and r.textVersion.id = :textVersionId "
                                + "and r.wave = :wave "
                                + "and r.status in (:queued, :running)",
                        UUID.class)
                .parameter("articleId", articleId)
                .parameter("textVersionId", textVersionId)
                .parameter("wave", wave)
                .parameter("queued", CheckRunStatus.QUEUED.getId())
                .parameter("running", CheckRunStatus.RUNNING.getId())
                .maxResults(1)
                .optional()
                .isPresent());
    }

    /**
     * If wave 1 and {@link #isWaveFinished}, correlates {@link ArticleCycleProcess#MESSAGE_RUNS_FINISHED}.
     * No-op for wave != 1. Never throws.
     */
    public void notifyIfFinished(UUID articleId, int wave) {
        if (!engineProperties.isEnabled()) {
            return;
        }
        if (wave != 1) {
            return;
        }
        try {
            systemAuthenticator.withSystem(() -> {
                if (!isWaveFinished(articleId, wave)) {
                    return null;
                }
                Article article = dataManager.load(Article.class)
                        .id(articleId)
                        .fetchPlan(fetchPlanBuilder -> fetchPlanBuilder.add("office", FetchPlan.INSTANCE_NAME))
                        .optional()
                        .orElse(null);
                if (article == null || article.getOffice() == null) {
                    return null;
                }
                UUID officeId = article.getOffice().getId();
                MessageCorrelationResult result = engineClient.correlateMessage(
                        officeId.toString(),
                        articleId.toString(),
                        ArticleCycleProcess.MESSAGE_RUNS_FINISHED,
                        Map.of());
                if (result == MessageCorrelationResult.DELIVERED) {
                    log.debug("Correlated runsFinished for article {}", articleId);
                } else {
                    log.debug("runsFinished correlation for article {}: {}", articleId, result);
                }
                return null;
            });
        } catch (EngineException e) {
            log.warn("runsFinished correlation failed for article {}: {}", articleId, e.getMessage());
        } catch (RuntimeException e) {
            log.warn("runsFinished correlation failed for article {}: {}", articleId, e.getMessage());
        }
    }

    /**
     * Registers {@code notifyIfFinished(articleId, wave)} after the current transaction commits,
     * or runs immediately if no synchronization is active.
     */
    public void scheduleNotifyIfFinishedAfterCommit(UUID articleId, int wave) {
        Runnable notify = () -> notifyIfFinished(articleId, wave);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    notify.run();
                }
            });
        } else {
            notify.run();
        }
    }
}