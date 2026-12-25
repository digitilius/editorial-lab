// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticleState;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.WorkAction;
import com.digitilius.editoriallab.entity.WorkActionStatus;
import com.digitilius.editoriallab.entity.WorkSubjectType;
import io.jmix.core.DataManager;
import io.jmix.core.FetchPlan;
import io.jmix.core.security.SystemAuthenticator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

/**
 * Polling safety net for lost or late webhooks, at startup and then every minute.
 *
 * <p>It starts the process for articles in DRAFT that have none (articles created before step 1.7 or
 * while the engine was down) and, per office, compares the active engine tasks with the open work
 * actions; an article whose tasks or assignees differ, or whose process has no active task any more,
 * is reconciled through {@link TaskProjection}.
 */
@Component
public class ProcessReconciler {

    /** Articles started per run, so a backlog does not block the scheduler thread for long. */
    static final int START_BATCH = 100;

    private static final Logger log = LoggerFactory.getLogger(ProcessReconciler.class);

    private final EngineProperties properties;
    private final EngineClient engineClient;
    private final ArticleProcessStarter articleProcessStarter;
    private final TaskProjection taskProjection;
    private final WaveCompletionService waveCompletionService;
    private final DataManager dataManager;
    private final SystemAuthenticator systemAuthenticator;
    private final AtomicBoolean running = new AtomicBoolean();

    public ProcessReconciler(EngineProperties properties,
                             EngineClient engineClient,
                             ArticleProcessStarter articleProcessStarter,
                             TaskProjection taskProjection,
                             WaveCompletionService waveCompletionService,
                             DataManager dataManager,
                             SystemAuthenticator systemAuthenticator) {
        this.properties = properties;
        this.engineClient = engineClient;
        this.articleProcessStarter = articleProcessStarter;
        this.taskProjection = taskProjection;
        this.waveCompletionService = waveCompletionService;
        this.dataManager = dataManager;
        this.systemAuthenticator = systemAuthenticator;
    }

    @EventListener(ApplicationReadyEvent.class)
    @Order(100)
    public void onStartup() {
        if (properties.isEnabled() && properties.isPollingEnabled()) {
            reconcileAll();
        }
    }

    @Scheduled(fixedDelayString = "${editorial.engine.poll-interval:PT1M}",
            initialDelayString = "${editorial.engine.poll-interval:PT1M}")
    public void poll() {
        if (properties.isEnabled() && properties.isPollingEnabled()) {
            reconcileAll();
        }
    }

    /** One reconciliation run; skipped when another run is still going. */
    public void reconcileAll() {
        if (!running.compareAndSet(false, true)) {
            return;
        }
        try {
            startMissingProcesses();
            List<UUID> officeIds = systemAuthenticator.withSystem(() -> dataManager.load(EditorialOffice.class)
                    .all()
                    .list()
                    .stream()
                    .map(EditorialOffice::getId)
                    .toList());
            for (UUID officeId : officeIds) {
                try {
                    reconcileOffice(officeId);
                } catch (EngineException e) {
                    log.warn("Office {} not reconciled: {}", officeId, e.getMessage());
                    if (e instanceof EngineUnavailableException) {
                        return;
                    }
                }
            }
        } finally {
            running.set(false);
        }
    }

    private void startMissingProcesses() {
        List<UUID> articleIds = systemAuthenticator.withSystem(() -> dataManager.load(Article.class)
                .query("select e from editlab_Article e where e.processInstanceId is null and e.state = :draft "
                        + "order by e.createdDate")
                .parameter("draft", ArticleState.DRAFT.getId())
                .maxResults(START_BATCH)
                .list()
                .stream()
                .map(Article::getId)
                .toList());
        for (UUID articleId : articleIds) {
            if (articleProcessStarter.tryStart(articleId).isEmpty()) {
                // The engine is failing; try the rest on the next run.
                return;
            }
        }
    }

    private void reconcileOffice(UUID officeId) {
        Map<String, List<EngineTask>> activeByProcess = engineClient.tasksOfTenant(officeId.toString()).stream()
                .collect(Collectors.groupingBy(EngineTask::processInstanceId));
        List<Article> articles = systemAuthenticator.withSystem(() -> dataManager.load(Article.class)
                .query("select e from editlab_Article e where e.office.id = :office "
                        + "and e.processInstanceId is not null and e.state in :states")
                .parameter("office", officeId)
                .parameter("states", List.of(
                        ArticleState.DRAFT.getId(),
                        ArticleState.ASSIGNMENT.getId(),
                        ArticleState.REVIEW.getId(),
                        ArticleState.MEANING_CLOSED.getId(),
                        ArticleState.READY_TO_RELEASE.getId()))
                .list());
        if (articles.isEmpty()) {
            return;
        }
        Map<UUID, Map<String, String>> openByArticle = new HashMap<>();
        systemAuthenticator.withSystem(() -> dataManager.load(WorkAction.class)
                        .query("select e from editlab_WorkAction e where e.office.id = :office and e.status = :open")
                        .parameter("office", officeId)
                        .parameter("open", WorkActionStatus.OPEN.getId())
                        .fetchPlan(builder -> builder.addFetchPlan(FetchPlan.BASE)
                                .add("membership", FetchPlan.INSTANCE_NAME))
                        .list())
                .forEach(action -> {
                    if (action.getSubjectType() != WorkSubjectType.ARTICLE) {
                        return;
                    }
                    openByArticle
                            .computeIfAbsent(action.getSubjectId(), id -> new HashMap<>())
                            .put(action.getTaskId(),
                                    action.getMembership() == null ? null : action.getMembership().getId().toString());
                });
        for (Article article : articles) {
            Map<String, String> engineView = new HashMap<>();
            for (EngineTask task : activeByProcess.getOrDefault(article.getProcessInstanceId(), List.of())) {
                engineView.put(task.id(), task.assignee());
            }
            Map<String, String> coreView = openByArticle.getOrDefault(article.getId(), Map.of());
            if (engineView.isEmpty() || !Objects.equals(engineView, coreView)) {
                taskProjection.reconcileArticle(article.getId());
            }
            if (engineView.isEmpty() && article.getState() == ArticleState.DRAFT) {
                waveCompletionService.notifyIfFinished(article.getId(), 1);
            }
        }
    }
}
