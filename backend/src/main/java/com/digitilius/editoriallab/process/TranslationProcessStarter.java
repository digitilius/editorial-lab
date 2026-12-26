// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.OfficeProcess;
import com.digitilius.editoriallab.entity.WorkSubjectType;
import io.jmix.core.DataManager;
import io.jmix.core.FetchPlan;
import io.jmix.core.security.SystemAuthenticator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Starts {@link TranslationCycleProcess#PROCESS_KEY} for a translation article created from digest selection.
 */
@Component
public class TranslationProcessStarter {

    private static final Logger log = LoggerFactory.getLogger(TranslationProcessStarter.class);

    private final EngineClient engineClient;
    private final EngineProperties properties;
    private final ProcessDeployer processDeployer;
    private final DataManager dataManager;
    private final SystemAuthenticator systemAuthenticator;

    public TranslationProcessStarter(EngineClient engineClient,
                                     EngineProperties properties,
                                     ProcessDeployer processDeployer,
                                     DataManager dataManager,
                                     SystemAuthenticator systemAuthenticator) {
        this.engineClient = engineClient;
        this.properties = properties;
        this.processDeployer = processDeployer;
        this.dataManager = dataManager;
        this.systemAuthenticator = systemAuthenticator;
    }

    /**
     * Starts translationCycle synchronously and stores the instance id on the article.
     *
     * @throws EngineException when the engine is disabled or fails
     */
    public String startSynchronously(UUID articleId) {
        if (!properties.isEnabled()) {
            throw new EngineException("Engine integration is disabled");
        }
        return systemAuthenticator.withSystem(() -> {
            Article article = dataManager.load(Article.class)
                    .id(articleId)
                    .fetchPlan(builder -> builder.addFetchPlan(FetchPlan.BASE).add("office", FetchPlan.INSTANCE_NAME))
                    .one();
            if (article.getProcessInstanceId() != null) {
                return article.getProcessInstanceId();
            }
            UUID officeId = article.getOffice().getId();
            requireTranslationOfficeProcess(officeId);
            String tenantId = officeId.toString();
            String businessKey = articleId.toString();
            processDeployer.ensureDeployed(officeId);

            List<EngineProcessInstance> running = engineClient.findProcessInstances(tenantId, businessKey);
            String processInstanceId;
            if (!running.isEmpty()) {
                processInstanceId = running.getFirst().id();
                log.info("Article {} already has running translation process {}", articleId, processInstanceId);
            } else {
                Map<String, String> variables = new LinkedHashMap<>();
                variables.put(TranslationCycleProcess.VAR_ARTICLE_ID, businessKey);
                variables.put(TranslationCycleProcess.VAR_OFFICE_ID, tenantId);
                variables.put(TranslationCycleProcess.VAR_WAVE_TIMEOUT, properties.getWaveTimeout().toString());
                processInstanceId = engineClient
                        .startProcess(TranslationCycleProcess.PROCESS_KEY, businessKey, tenantId, variables)
                        .id();
                log.info("Started translation process {} for article {}", processInstanceId, articleId);
            }
            storeProcessInstanceId(articleId, processInstanceId);
            return processInstanceId;
        });
    }

    private void requireTranslationOfficeProcess(UUID officeId) {
        systemAuthenticator.withSystem(() -> {
            boolean found = dataManager.loadValue(
                            "select count(op) from editlab_OfficeProcess op where op.office.id = :officeId "
                                    + "and op.processKey = :key and op.subjectType = :subject and op.active = true",
                            Long.class)
                    .parameter("officeId", officeId)
                    .parameter("key", TranslationCycleProcess.PROCESS_KEY)
                    .parameter("subject", WorkSubjectType.ARTICLE.getId())
                    .one() > 0;
            if (!found) {
                throw new IllegalStateException("No active translationCycle OfficeProcess for office " + officeId);
            }
            return null;
        });
    }

    /**
     * Stores the instance id in the caller's transaction: the translation article was created (and its row
     * locked) by that same transaction, so a separate REQUIRES_NEW transaction would wait on its own lock.
     * If the caller rolls back later, a retry finds the already started instance by business key.
     */
    private void storeProcessInstanceId(UUID articleId, String processInstanceId) {
        Article article = dataManager.load(Article.class).id(articleId).one();
        article.setProcessInstanceId(processInstanceId);
        dataManager.save(article);
    }
}