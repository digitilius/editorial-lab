// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process.worker;

import com.digitilius.editoriallab.checks.engine.CheckRunLifecycle;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.CheckRun;
import com.digitilius.editoriallab.entity.CheckRunStatus;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.TextVersion;
import com.digitilius.editoriallab.process.ArticleCycleProcess;
import com.digitilius.editoriallab.service.ArticleNotFoundException;
import com.digitilius.editoriallab.service.EventLog;
import io.jmix.core.DataManager;
import io.jmix.core.FetchPlan;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
class ChecksExpireHandler implements ExternalJobHandler {

    static final String EXPIRE_MESSAGE = "Wave 1 check run expired (process timeout)";

    private final DataManager dataManager;
    private final CheckRunLifecycle checkRunLifecycle;
    private final EventLog eventLog;

    ChecksExpireHandler(DataManager dataManager, CheckRunLifecycle checkRunLifecycle, EventLog eventLog) {
        this.dataManager = dataManager;
        this.checkRunLifecycle = checkRunLifecycle;
        this.eventLog = eventLog;
    }

    @Override
    public String topic() {
        return ArticleCycleProcess.TOPIC_CHECKS_EXPIRE;
    }

    @Override
    public ExternalJobResult handle(ExternalJobContext context) throws Exception {
        if (!ArticleCycleProcess.ELEMENT_ST_EXPIRE1.equals(context.elementId())) {
            throw new ExternalJobPermanentFailureException(
                    "Unsupported checks.expire elementId: " + context.elementId());
        }

        UUID officeId = context.officeId();
        UUID articleId = context.articleId();

        dataManager.load(EditorialOffice.class)
                .id(officeId)
                .optional()
                .orElseThrow(() ->
                        new ExternalJobPermanentFailureException("Office not found: " + officeId));

        Article article = loadArticleOrFail(articleId);
        if (!Objects.equals(article.getOffice().getId(), officeId)) {
            throw new ExternalJobPermanentFailureException(
                    "Article " + articleId + " does not belong to office " + officeId);
        }

        TextVersion currentVersion = article.getCurrentVersion();
        if (currentVersion == null) {
            return ExternalJobResult.EMPTY;
        }

        List<CheckRun> activeRuns = dataManager.load(CheckRun.class)
                .query("select r from editlab_CheckRun r "
                        + "where r.article.id = :articleId "
                        + "and r.textVersion.id = :textVersionId "
                        + "and r.wave = :wave "
                        + "and r.status in (:queued, :running)")
                .parameter("articleId", articleId)
                .parameter("textVersionId", currentVersion.getId())
                .parameter("wave", 1)
                .parameter("queued", CheckRunStatus.QUEUED.getId())
                .parameter("running", CheckRunStatus.RUNNING.getId())
                .list();

        for (CheckRun run : activeRuns) {
            checkRunLifecycle.markRunFailed(run.getId(), EXPIRE_MESSAGE, eventLog);
        }
        return ExternalJobResult.EMPTY;
    }

    private Article loadArticleOrFail(UUID articleId) throws ExternalJobPermanentFailureException {
        try {
            return dataManager.load(Article.class)
                    .id(articleId)
                    .fetchPlan(fetchPlanBuilder -> fetchPlanBuilder
                            .addFetchPlan(FetchPlan.BASE)
                            .add("office", FetchPlan.INSTANCE_NAME)
                            .add("currentVersion", FetchPlan.INSTANCE_NAME))
                    .optional()
                    .orElseThrow(() -> new ArticleNotFoundException(articleId));
        } catch (ArticleNotFoundException e) {
            throw new ExternalJobPermanentFailureException(e.getMessage(), e);
        }
    }
}