// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticleState;
import com.digitilius.editoriallab.entity.EventType;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.WorkAction;
import com.digitilius.editoriallab.entity.WorkActionStatus;
import com.digitilius.editoriallab.entity.WorkActionType;
import com.digitilius.editoriallab.events.DomainEventSsePublisher;
import com.digitilius.editoriallab.service.EventLog;
import io.jmix.core.DataManager;
import io.jmix.core.FetchPlan;
import io.jmix.core.TimeSource;
import io.jmix.core.security.SystemAuthenticator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Brings the core in line with the engine for one article: work actions, article state and current
 * assignee. It always reads the current tasks of the process over REST and never trusts the order or
 * the content of webhooks, so it is idempotent and can be called from webhooks, polling and actions.
 *
 * <p>Mapping of the first slice: an active {@code tDraft} means DRAFT and the author, an active
 * {@code tReview} means REVIEW and its assignee (empty while it waits in the editor pool), a finished
 * process means MEANING_CLOSED.
 */
@Service
public class TaskProjection {

    private static final Logger log = LoggerFactory.getLogger(TaskProjection.class);

    private final EngineClient engineClient;
    private final DataManager dataManager;
    private final SystemAuthenticator systemAuthenticator;
    private final EventLog eventLog;
    private final DomainEventSsePublisher domainEventSsePublisher;
    private final TimeSource timeSource;
    private final TransactionTemplate requiresNew;

    public TaskProjection(EngineClient engineClient,
                          DataManager dataManager,
                          SystemAuthenticator systemAuthenticator,
                          EventLog eventLog,
                          DomainEventSsePublisher domainEventSsePublisher,
                          TimeSource timeSource,
                          PlatformTransactionManager transactionManager) {
        this.engineClient = engineClient;
        this.dataManager = dataManager;
        this.systemAuthenticator = systemAuthenticator;
        this.eventLog = eventLog;
        this.domainEventSsePublisher = domainEventSsePublisher;
        this.timeSource = timeSource;
        this.requiresNew = new TransactionTemplate(transactionManager);
        this.requiresNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /** Work action type of a task definition key of the first slice; empty for an unknown task. */
    public static Optional<WorkActionType> actionTypeOf(String taskDefinitionKey) {
        return switch (taskDefinitionKey) {
            case FirstSliceProcess.TASK_DRAFT -> Optional.of(WorkActionType.SELF_CHECK);
            case FirstSliceProcess.TASK_REVIEW -> Optional.of(WorkActionType.REVIEW);
            default -> Optional.empty();
        };
    }

    /**
     * Reconciles the article with its process.
     *
     * @return the article state after the reconciliation, or empty when the article has no process
     * @throws EngineException when the engine cannot be read; nothing is changed then
     */
    public Optional<ArticleState> reconcileArticle(UUID articleId) {
        return systemAuthenticator.withSystem(() -> {
            Optional<Article> found = dataManager.load(Article.class).id(articleId).optional();
            if (found.isEmpty() || found.get().getProcessInstanceId() == null) {
                return Optional.<ArticleState>empty();
            }
            String processInstanceId = found.get().getProcessInstanceId();
            List<EngineTask> active = engineClient.tasksOfProcessInstance(processInstanceId);
            boolean finished = active.isEmpty() && engineClient.getHistoricProcessInstance(processInstanceId)
                    .map(EngineHistoricProcessInstance::finished)
                    .orElse(false);
            return Optional.ofNullable(requiresNew.execute(status -> apply(articleId, active, finished)));
        });
    }

    /** Finds the article of a process instance. */
    public Optional<UUID> findArticleByProcessInstance(String processInstanceId) {
        return systemAuthenticator.withSystem(() -> dataManager.load(Article.class)
                .query("select e from editlab_Article e where e.processInstanceId = :pid")
                .parameter("pid", processInstanceId)
                .optional()
                .map(Article::getId));
    }

    private ArticleState apply(UUID articleId, List<EngineTask> active, boolean finished) {
        Article article = dataManager.load(Article.class)
                .id(articleId)
                .fetchPlan(builder -> builder.addFetchPlan(FetchPlan.BASE)
                        .add("office", FetchPlan.BASE)
                        .add("author", FetchPlan.BASE)
                        .add("currentAssignee", FetchPlan.BASE))
                .one();
        OffsetDateTime now = timeSource.now().toOffsetDateTime();

        Set<String> activeTaskIds = new HashSet<>();
        EngineTask current = null;
        for (EngineTask task : active) {
            Optional<WorkActionType> type = actionTypeOf(task.taskDefinitionKey());
            if (type.isEmpty()) {
                log.warn("Article {} has an unknown task {} ({})", articleId, task.id(), task.taskDefinitionKey());
                continue;
            }
            activeTaskIds.add(task.id());
            Membership assignee = resolveMembership(article, task.assignee());
            upsertOpenAction(article, task, type.get(), assignee, now);
            if (current == null || FirstSliceProcess.TASK_REVIEW.equals(task.taskDefinitionKey())) {
                current = task;
            }
        }
        closeFinishedActions(articleId, activeTaskIds, now);

        ArticleState newState = article.getState();
        Membership newAssignee = article.getCurrentAssignee();
        if (current != null) {
            if (FirstSliceProcess.TASK_REVIEW.equals(current.taskDefinitionKey())) {
                newState = ArticleState.REVIEW;
                newAssignee = resolveMembership(article, current.assignee());
            } else {
                newState = ArticleState.DRAFT;
                newAssignee = article.getAuthor();
            }
        } else if (finished) {
            newState = ArticleState.MEANING_CLOSED;
        }

        ArticleState oldState = article.getState();
        boolean stateChanged = newState != oldState;
        boolean assigneeChanged = !Objects.equals(idOf(newAssignee), idOf(article.getCurrentAssignee()));
        if (stateChanged || assigneeChanged) {
            article.setState(newState);
            article.setCurrentAssignee(newAssignee);
            Article saved = dataManager.save(article);
            if (stateChanged) {
                Map<String, Object> payload = new LinkedHashMap<>();
                payload.put("from", oldState == null ? null : oldState.getId());
                payload.put("to", newState == null ? null : newState.getId());
                eventLog.append(EventType.STATE_CHANGED, saved.getOffice(), saved, null, null, null, payload);
            }
            domainEventSsePublisher.publishArticleChanged(saved.getOffice(), saved);
        }
        return newState;
    }

    private void upsertOpenAction(Article article,
                                  EngineTask task,
                                  WorkActionType type,
                                  @Nullable Membership assignee,
                                  OffsetDateTime now) {
        Optional<WorkAction> existing = dataManager.load(WorkAction.class)
                .query("select e from editlab_WorkAction e where e.taskId = :taskId")
                .parameter("taskId", task.id())
                .fetchPlan(builder -> builder.addFetchPlan(FetchPlan.BASE).add("membership", FetchPlan.BASE))
                .optional();
        if (existing.isPresent()) {
            WorkAction action = existing.get();
            if (action.getStatus() == WorkActionStatus.OPEN
                    && !Objects.equals(idOf(action.getMembership()), idOf(assignee))) {
                action.setMembership(assignee);
                dataManager.save(action);
            }
            return;
        }
        WorkAction action = dataManager.create(WorkAction.class);
        action.setArticle(article);
        action.setOffice(article.getOffice());
        action.setMembership(assignee);
        action.setActionType(type);
        action.setTaskId(task.id());
        action.setTaskDefinitionKey(task.taskDefinitionKey());
        action.setStatus(WorkActionStatus.OPEN);
        action.setCreatedAt(task.createTime() == null ? now : task.createTime().atOffset(ZoneOffset.UTC));
        WorkAction saved = dataManager.save(action);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("actionType", type.getId());
        payload.put("taskId", task.id());
        eventLog.append(EventType.ACTION_CREATED, article.getOffice(), article, null,
                "WorkAction", saved.getId(), payload);
    }

    private void closeFinishedActions(UUID articleId, Set<String> activeTaskIds, OffsetDateTime now) {
        List<WorkAction> open = dataManager.load(WorkAction.class)
                .query("select e from editlab_WorkAction e where e.article.id = :articleId and e.status = :status")
                .parameter("articleId", articleId)
                .parameter("status", WorkActionStatus.OPEN.getId())
                .list();
        for (WorkAction action : open) {
            if (!activeTaskIds.contains(action.getTaskId())) {
                action.setStatus(WorkActionStatus.DONE);
                action.setClosedAt(now);
                dataManager.save(action);
            }
        }
    }

    @Nullable
    private Membership resolveMembership(Article article, @Nullable String assignee) {
        if (assignee == null || assignee.isBlank()) {
            return null;
        }
        UUID membershipId;
        try {
            membershipId = UUID.fromString(assignee);
        } catch (IllegalArgumentException e) {
            log.warn("Task assignee {} of article {} is not a membership id", assignee, article.getId());
            return null;
        }
        return dataManager.load(Membership.class)
                .id(membershipId)
                .fetchPlan(builder -> builder.addFetchPlan(FetchPlan.BASE).add("office", FetchPlan.BASE))
                .optional()
                .filter(m -> m.getOffice() != null && m.getOffice().getId().equals(article.getOffice().getId()))
                .orElse(null);
    }

    @Nullable
    private static UUID idOf(@Nullable Membership membership) {
        return membership == null ? null : membership.getId();
    }
}
