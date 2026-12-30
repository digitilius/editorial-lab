// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.CheckType;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.RunScope;
import io.jmix.core.DataManager;
import io.jmix.core.FetchPlan;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.UUID;

@Service("editlab_OnboardingDemoChecksService")
public class OnboardingDemoChecksService {

    private static final Logger log = LoggerFactory.getLogger(OnboardingDemoChecksService.class);

    private static final List<CheckType> DEMO_CHECK_TYPES = List.of(CheckType.TYPOGRAPHY, CheckType.STYLE);

    private final DataManager dataManager;
    private final CheckRunService checkRunService;
    private final TransactionTemplate requiresNew;

    public OnboardingDemoChecksService(DataManager dataManager,
                                       CheckRunService checkRunService,
                                       PlatformTransactionManager transactionManager) {
        this.dataManager = dataManager;
        this.checkRunService = checkRunService;
        this.requiresNew = new TransactionTemplate(transactionManager);
        this.requiresNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /**
     * Enqueues wave-1 checks for the office demo article when it has no runs yet. Failures are logged and ignored.
     */
    public void ensureDemoArticleChecks(UUID articleId, @Nullable UUID initiatorMembershipId) {
        requiresNew.executeWithoutResult(status -> {
            Article article = dataManager.load(Article.class)
                    .id(articleId)
                    .fetchPlan(fp -> fp.addFetchPlan(FetchPlan.BASE)
                            .add("office", office -> office
                                    .addFetchPlan(FetchPlan.BASE)
                                    .add("demoArticle", FetchPlan.INSTANCE_NAME)))
                    .optional()
                    .orElse(null);
            if (article == null) {
                return;
            }
            EditorialOffice office = article.getOffice();
            if (office == null || office.getDemoArticle() == null) {
                return;
            }
            if (!articleId.equals(office.getDemoArticle().getId())) {
                return;
            }

            Long runCount = dataManager.loadValue(
                            "select count(r) from editlab_CheckRun r where r.article.id = :articleId",
                            Long.class)
                    .parameter("articleId", articleId)
                    .one();
            if (runCount != null && runCount > 0) {
                return;
            }

            try {
                checkRunService.enqueue(
                        articleId,
                        DEMO_CHECK_TYPES,
                        RunScope.FULL,
                        false,
                        initiatorMembershipId);
            } catch (Exception ex) {
                log.warn("Demo article check enqueue failed for article {}", articleId, ex);
                status.setRollbackOnly();
            }
        });
    }
}