// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process.worker;

import com.digitilius.editoriallab.checks.wave.CheckWaveConfiguration;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.CheckType;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.OfficeSettings;
import com.digitilius.editoriallab.entity.TextVersion;
import com.digitilius.editoriallab.process.ArticleCycleProcess;
import com.digitilius.editoriallab.process.ProcessDefinitionKeyResolver;
import com.digitilius.editoriallab.process.TranslationCycleProcess;
import com.digitilius.editoriallab.process.WaveCompletionService;
import com.digitilius.editoriallab.service.ArticleHasNoCommittedVersionException;
import com.digitilius.editoriallab.service.ArticleNotFoundException;
import com.digitilius.editoriallab.service.CheckRunService;
import io.jmix.core.DataManager;
import io.jmix.core.FetchPlan;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
class ChecksEnqueueHandler implements ExternalJobHandler {

    private final DataManager dataManager;
    private final CheckWaveConfiguration waveConfiguration;
    private final CheckRunService checkRunService;
    private final WaveCompletionService waveCompletionService;
    private final ProcessDefinitionKeyResolver processDefinitionKeyResolver;

    ChecksEnqueueHandler(
            DataManager dataManager,
            CheckWaveConfiguration waveConfiguration,
            CheckRunService checkRunService,
            WaveCompletionService waveCompletionService,
            ProcessDefinitionKeyResolver processDefinitionKeyResolver) {
        this.dataManager = dataManager;
        this.waveConfiguration = waveConfiguration;
        this.checkRunService = checkRunService;
        this.waveCompletionService = waveCompletionService;
        this.processDefinitionKeyResolver = processDefinitionKeyResolver;
    }

    @Override
    public String topic() {
        return ArticleCycleProcess.TOPIC_CHECKS_ENQUEUE;
    }

    @Override
    public ExternalJobResult handle(ExternalJobContext context) throws Exception {
        int wave = waveFromElementId(context.processInstanceId(), context.elementId());
        UUID officeId = context.officeId();
        UUID articleId = context.articleId();

        EditorialOffice office = dataManager.load(EditorialOffice.class)
                .id(officeId)
                .optional()
                .orElseThrow(() ->
                        new ExternalJobPermanentFailureException("Office not found: " + officeId));

        Article article = loadArticleOrFail(articleId);
        if (!Objects.equals(article.getOffice().getId(), officeId)) {
            throw new ExternalJobPermanentFailureException(
                    "Article " + articleId + " does not belong to office " + officeId);
        }

        OfficeSettings settings = dataManager.load(OfficeSettings.class)
                .query("select s from editlab_OfficeSettings s where s.office.id = :officeId")
                .parameter("officeId", officeId)
                .optional()
                .orElse(null);

        String processKey = processDefinitionKeyResolver.resolveOrMvpForChecks(context.processInstanceId());
        List<CheckType> types = waveConfiguration.effectiveTypesForWave(processKey, wave, settings);
        if (types.isEmpty()) {
            return ExternalJobResult.EMPTY;
        }

        TextVersion currentVersion = article.getCurrentVersion();
        if (currentVersion == null) {
            ArticleHasNoCommittedVersionException cause =
                    new ArticleHasNoCommittedVersionException(articleId);
            throw new ExternalJobPermanentFailureException(cause.getMessage(), cause);
        }

        Set<CheckType> existing =
                checkRunService.existingTypesForWave(articleId, currentVersion.getId(), wave);
        List<CheckType> toCreate = new ArrayList<>();
        for (CheckType type : types) {
            if (!existing.contains(type)) {
                toCreate.add(type);
            }
        }

        if (toCreate.isEmpty()) {
            return ExternalJobResult.EMPTY;
        }

        checkRunService.enqueue(articleId, toCreate, null, false, null, wave);
        return ExternalJobResult.EMPTY;
    }

    @Override
    public void afterComplete(ExternalJobContext context) {
        String elementId = context.elementId();
        int wave;
        if (ArticleCycleProcess.ELEMENT_ST_WAVE1.equals(elementId)) {
            wave = 1;
        } else if (ArticleCycleProcess.ELEMENT_ST_WAVE2.equals(elementId)) {
            wave = 2;
        } else {
            return;
        }
        waveCompletionService.notifyIfFinished(context.articleId(), wave);
    }

    private int waveFromElementId(String processInstanceId, String elementId)
            throws ExternalJobPermanentFailureException {
        if (TranslationCycleProcess.ELEMENT_ST_WAVE1.equals(elementId)
                || ArticleCycleProcess.ELEMENT_ST_WAVE1.equals(elementId)) {
            return 1;
        }
        if (ArticleCycleProcess.ELEMENT_ST_WAVE2.equals(elementId)) {
            String processKey = processDefinitionKeyResolver.resolveOrMvpForChecks(processInstanceId);
            if (TranslationCycleProcess.PROCESS_KEY.equals(processKey)) {
                throw new ExternalJobPermanentFailureException(
                        "Translation cycle has no wave 2; elementId: " + elementId);
            }
            return 2;
        }
        throw new ExternalJobPermanentFailureException(
                "Unsupported checks.enqueue elementId: " + elementId);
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