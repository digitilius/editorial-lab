// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticleSource;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.service.AgentIdentityService;
import io.jmix.core.DataManager;
import io.jmix.core.FetchPlan;
import io.jmix.core.security.SystemAuthenticator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Starts the article-cycle process for an article.
 *
 * <p>Article creation never fails because of the engine: the start runs after the creating transaction
 * commits, and an engine error is only logged; the article then keeps an empty
 * {@code processInstanceId} and the process is started later by the reconciliation job. Before
 * starting, the starter looks for a running instance with the article id as business key, so a retry
 * after a lost answer does not start a second process.
 */
@Component
public class ArticleProcessStarter {

    private static final Logger log = LoggerFactory.getLogger(ArticleProcessStarter.class);

    private final EngineClient engineClient;
    private final EngineProperties properties;
    private final ProcessDeployer processDeployer;
    private final DataManager dataManager;
    private final SystemAuthenticator systemAuthenticator;
    private final TransactionTemplate requiresNew;
    private final TaskProjection taskProjection;
    private final AgentIdentityService agentIdentityService;

    public ArticleProcessStarter(EngineClient engineClient,
                                 EngineProperties properties,
                                 ProcessDeployer processDeployer,
                                 DataManager dataManager,
                                 SystemAuthenticator systemAuthenticator,
                                 PlatformTransactionManager transactionManager,
                                 TaskProjection taskProjection,
                                 AgentIdentityService agentIdentityService) {
        this.engineClient = engineClient;
        this.properties = properties;
        this.processDeployer = processDeployer;
        this.dataManager = dataManager;
        this.systemAuthenticator = systemAuthenticator;
        this.requiresNew = new TransactionTemplate(transactionManager);
        this.requiresNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.taskProjection = taskProjection;
        this.agentIdentityService = agentIdentityService;
    }

    /**
     * Starts the process once the current transaction commits, or right away when there is none. Does
     * nothing when the engine integration is disabled.
     */
    public void startAfterCommit(UUID articleId) {
        if (!properties.isEnabled()) {
            return;
        }
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    tryStart(articleId);
                }
            });
        } else {
            tryStart(articleId);
        }
    }

    /**
     * Starts the process and stores its id on the article, swallowing engine errors.
     *
     * @return the process instance id, or empty when the engine is disabled or failed
     */
    public Optional<String> tryStart(UUID articleId) {
        if (!properties.isEnabled()) {
            return Optional.empty();
        }
        try {
            String processInstanceId = start(articleId);
            // The first work action appears right away instead of waiting for a webhook or polling.
            taskProjection.reconcileArticle(articleId);
            return Optional.of(processInstanceId);
        } catch (EngineException e) {
            log.warn("Process not started for article {}: {}", articleId, e.getMessage());
        } catch (RuntimeException e) {
            log.error("Process not started for article {}", articleId, e);
        }
        return Optional.empty();
    }

    /**
     * Starts the process for the article unless it already has one, and stores the instance id.
     *
     * @return the process instance id
     * @throws EngineException when the engine fails
     */
    public String start(UUID articleId) {
        return systemAuthenticator.withSystem(() -> {
            Article article = dataManager.load(Article.class)
                    .id(articleId)
                    .fetchPlan(builder -> builder.addFetchPlan(FetchPlan.BASE)
                            .add("office", FetchPlan.INSTANCE_NAME)
                            .add("author", FetchPlan.INSTANCE_NAME))
                    .one();
            if (article.getProcessInstanceId() != null) {
                return article.getProcessInstanceId();
            }
            if (article.getDigestItem() != null) {
                if (article.getProcessInstanceId() != null) {
                    return article.getProcessInstanceId();
                }
                throw new IllegalStateException("Translation articles must not start mvpArticleCycle");
            }
            UUID officeId = article.getOffice().getId();
            String tenantId = officeId.toString();
            String businessKey = articleId.toString();
            processDeployer.ensureDeployed(officeId);

            List<EngineProcessInstance> running = engineClient.findProcessInstances(tenantId, businessKey);
            String processInstanceId;
            if (!running.isEmpty()) {
                processInstanceId = running.getFirst().id();
                log.info("Article {} already has running process {}", articleId, processInstanceId);
            } else {
                Map<String, String> variables = new LinkedHashMap<>();
                variables.put(ArticleCycleProcess.VAR_ARTICLE_ID, businessKey);
                variables.put(ArticleCycleProcess.VAR_AUTHOR_ID, article.getAuthor().getId().toString());
                variables.put(ArticleCycleProcess.VAR_OFFICE_ID, tenantId);
                variables.put(ArticleCycleProcess.VAR_WAVE_TIMEOUT, properties.getWaveTimeout().toString());
                if (article.getSource() == ArticleSource.WRITER) {
                    Membership agentMembership = agentIdentityService.ensureAgent(officeId);
                    variables.put(ArticleCycleProcess.VAR_WRITER_MODE, ArticleCycleProcess.WRITER_MODE_TRUE);
                    variables.put(ArticleCycleProcess.VAR_WRITER_ID, agentMembership.getId().toString());
                }
                processInstanceId = engineClient.startProcess(ArticleCycleProcess.PROCESS_KEY, businessKey, tenantId, variables).id();
                log.info("Started process {} for article {}", processInstanceId, articleId);
            }
            storeProcessInstanceId(articleId, processInstanceId);
            return processInstanceId;
        });
    }

    private void storeProcessInstanceId(UUID articleId, String processInstanceId) {
        requiresNew.executeWithoutResult(status -> {
            Article article = dataManager.load(Article.class).id(articleId).one();
            article.setProcessInstanceId(processInstanceId);
            dataManager.save(article);
        });
    }
}
