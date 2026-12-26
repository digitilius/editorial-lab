// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process.worker;

import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.process.EngineClient;
import com.digitilius.editoriallab.process.EngineHistoricProcessInstance;
import com.digitilius.editoriallab.process.EngineProcessInstance;
import com.digitilius.editoriallab.process.TranslationCycleProcess;
import io.jmix.core.DataManager;
import io.jmix.core.FetchPlan;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component("editlab_TranslationJobSupport")
public class TranslationJobSupport {

    private final DataManager dataManager;
    private final EngineClient engineClient;

    public TranslationJobSupport(DataManager dataManager, EngineClient engineClient) {
        this.dataManager = dataManager;
        this.engineClient = engineClient;
    }

    public UUID resolveArticleId(ExternalJobContext context) throws ExternalJobPermanentFailureException {
        Map<String, Object> variables = context.variables();
        Object raw = variables.get(TranslationCycleProcess.VAR_ARTICLE_ID);
        if (raw != null) {
            String text = raw.toString().strip();
            if (!text.isEmpty()) {
                try {
                    return UUID.fromString(text);
                } catch (IllegalArgumentException exception) {
                    throw new ExternalJobPermanentFailureException("Invalid articleId: " + text, exception);
                }
            }
        }
        String processInstanceId = context.processInstanceId();
        Optional<String> businessKey = engineClient
                .getProcessInstance(processInstanceId)
                .map(EngineProcessInstance::businessKey);
        if (businessKey.isEmpty() || businessKey.get().isBlank()) {
            businessKey = engineClient
                    .getHistoricProcessInstance(processInstanceId)
                    .map(EngineHistoricProcessInstance::businessKey);
        }
        String key = businessKey.orElse("").strip();
        if (key.isEmpty()) {
            throw new ExternalJobPermanentFailureException(
                    "External job " + context.jobId() + " has no articleId and no process business key");
        }
        try {
            return UUID.fromString(key);
        } catch (IllegalArgumentException exception) {
            throw new ExternalJobPermanentFailureException("Invalid article business key: " + key, exception);
        }
    }

    public void requireElementId(ExternalJobContext context, String expectedElementId)
            throws ExternalJobPermanentFailureException {
        if (!expectedElementId.equals(context.elementId())) {
            throw new ExternalJobPermanentFailureException(
                    "Unsupported translation elementId: " + context.elementId());
        }
    }

    public Article loadArticleForOffice(UUID articleId, UUID officeId) throws ExternalJobPermanentFailureException {
        Article article = dataManager.load(Article.class)
                .id(articleId)
                .fetchPlan(fp -> fp.addFetchPlan(FetchPlan.BASE).add("office", FetchPlan.INSTANCE_NAME))
                .optional()
                .orElse(null);
        if (article == null) {
            throw new ExternalJobPermanentFailureException("Article not found: " + articleId);
        }
        if (!Objects.equals(article.getOffice().getId(), officeId)) {
            throw new ExternalJobPermanentFailureException(
                    "Article " + articleId + " does not belong to office " + officeId);
        }
        return article;
    }
}