// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticleState;
import com.digitilius.editoriallab.entity.Digest;
import com.digitilius.editoriallab.entity.DigestStatus;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.EventType;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.WorkAction;
import com.digitilius.editoriallab.entity.WorkActionStatus;
import com.digitilius.editoriallab.entity.WorkActionType;
import com.digitilius.editoriallab.entity.WorkSubjectType;
import com.digitilius.editoriallab.events.DomainEventSsePublisher;
import com.digitilius.editoriallab.service.EventLog;
import io.jmix.core.DataManager;
import io.jmix.core.FetchPlan;
import io.jmix.core.TimeSource;
import io.jmix.core.security.SystemAuthenticator;
import jakarta.persistence.OptimisticLockException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.lang.Nullable;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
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
 * Brings the core in line with the engine for a process instance: work actions and, for the article
 * cycle only, article state and current assignee. It always reads the current tasks of the process over
 * REST and never trusts the order or the content of webhooks.
 */
@Service
public class TaskProjection {

    private static final Logger log = LoggerFactory.getLogger(TaskProjection.class);

    private static final int RECONCILE_MAX_ATTEMPTS = 3;

    private final EngineClient engineClient;
    private final DataManager dataManager;
    private final SystemAuthenticator systemAuthenticator;
    private final EventLog eventLog;
    private final DomainEventSsePublisher domainEventSsePublisher;
    private final TimeSource timeSource;
    private final TransactionTemplate requiresNew;
    private final ProcessInstanceSubjectResolver subjectResolver;
    private final WorkSubjectTitleResolver titleResolver;

    public TaskProjection(EngineClient engineClient,
                          DataManager dataManager,
                          SystemAuthenticator systemAuthenticator,
                          EventLog eventLog,
                          DomainEventSsePublisher domainEventSsePublisher,
                          TimeSource timeSource,
                          PlatformTransactionManager transactionManager,
                          ProcessInstanceSubjectResolver subjectResolver,
                          WorkSubjectTitleResolver titleResolver) {
        this.engineClient = engineClient;
        this.dataManager = dataManager;
        this.systemAuthenticator = systemAuthenticator;
        this.eventLog = eventLog;
        this.domainEventSsePublisher = domainEventSsePublisher;
        this.timeSource = timeSource;
        this.requiresNew = new TransactionTemplate(transactionManager);
        this.requiresNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.subjectResolver = subjectResolver;
        this.titleResolver = titleResolver;
    }

    public static Optional<WorkActionType> actionTypeOf(String processDefinitionKey, String taskDefinitionKey) {
        return ProcessTaskMappings.actionTypeOf(processDefinitionKey, taskDefinitionKey);
    }

    /**
     * Reconciles work actions and article state for a process instance.
   *
   * @return article state after reconciliation when the subject is an article on the MVP cycle; empty
   *     otherwise or when the instance is unknown
   */
    public Optional<ArticleState> reconcileProcessInstance(String processInstanceId) {
        return systemAuthenticator.withSystem(() -> {
            Optional<WorkSubjectRef> subject = subjectResolver.resolve(processInstanceId, null, null);
            if (subject.isEmpty()) {
                return Optional.empty();
            }
            return reconcileProcessInstance(processInstanceId, subject.get());
        });
    }

    /** Reconciles work actions and (for MVP article cycle) article state for an already-resolved subject. */
    public Optional<ArticleState> reconcileProcessInstance(String processInstanceId, WorkSubjectRef ref) {
        return systemAuthenticator.withSystem(() -> {
            List<EngineTask> active = engineClient.tasksOfProcessInstance(processInstanceId);
            boolean finished = false;
            String endActivityId = null;
            if (active.isEmpty()) {
                Optional<EngineHistoricProcessInstance> historic =
                        engineClient.getHistoricProcessInstance(processInstanceId);
                if (historic.map(EngineHistoricProcessInstance::finished).orElse(false)) {
                    finished = true;
                    String fromHistoric = historic.get().endActivityId();
                    if (fromHistoric != null && !fromHistoric.isBlank()) {
                        endActivityId = fromHistoric;
                    } else {
                        endActivityId = engineClient.endEventActivityId(processInstanceId).orElse(null);
                    }
                }
            }
            boolean processFinished = finished;
            String resolvedEndId = endActivityId;
            for (int attempt = 1; attempt <= RECONCILE_MAX_ATTEMPTS; attempt++) {
                try {
                    return Optional.ofNullable(requiresNew.execute(
                            status -> apply(ref, active, processFinished, resolvedEndId)));
                } catch (RuntimeException ex) {
                    if (!isOptimisticLockConflict(ex)) {
                        throw ex;
                    }
                    if (attempt == RECONCILE_MAX_ATTEMPTS) {
                        throw ex;
                    }
                    log.info(
                            "Optimistic lock during task projection for process {} (attempt {}/{}), retrying",
                            processInstanceId,
                            attempt,
                            RECONCILE_MAX_ATTEMPTS);
                }
            }
            throw new IllegalStateException("reconcile retry loop fell through");
        });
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
            return reconcileProcessInstance(found.get().getProcessInstanceId());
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

    @Nullable
    private ArticleState apply(WorkSubjectRef subject,
                               List<EngineTask> active,
                               boolean finished,
                               @Nullable String endActivityId) {
        String processKey = subject.processDefinitionKey() != null
                ? subject.processDefinitionKey()
                : ArticleCycleProcess.PROCESS_KEY;
        Article article = null;
        if (subject.subjectType() == WorkSubjectType.ARTICLE) {
            article = dataManager.load(Article.class)
                    .id(subject.subjectId())
                    .fetchPlan(builder -> builder.addFetchPlan(FetchPlan.BASE)
                            .add("office", FetchPlan.BASE)
                            .add("author", FetchPlan.BASE)
                            .add("currentAssignee", FetchPlan.BASE))
                    .optional()
                    .orElse(null);
        }
        EditorialOffice office = dataManager.load(EditorialOffice.class).id(subject.officeId()).one();
        String subjectTitle = titleResolver.resolve(subject.subjectType(), subject.subjectId());
        OffsetDateTime now = timeSource.now().toOffsetDateTime();

        Set<String> activeTaskIds = new HashSet<>();
        EngineTask current = null;
        int currentPriority = -1;
        for (EngineTask task : active) {
            Optional<WorkActionType> type = ProcessTaskMappings.actionTypeOf(processKey, task.taskDefinitionKey());
            if (type.isEmpty()) {
                log.warn("Subject {} has an unknown task {} ({})", subject.subjectId(), task.id(),
                        task.taskDefinitionKey());
                continue;
            }
            activeTaskIds.add(task.id());
            Membership assignee = assigneeForTask(processKey, article, subject.officeId(), task);
            upsertOpenAction(subject, office, subjectTitle, task, type.get(), assignee, now);
            if (article != null) {
                int priority = taskStagePriority(processKey, task.taskDefinitionKey());
                if (priority > currentPriority) {
                    current = task;
                    currentPriority = priority;
                }
            }
        }
        closeFinishedActions(subject.subjectType(), subject.subjectId(), activeTaskIds, now);

        if (DigestCycleProcess.PROCESS_KEY.equals(processKey)
                && subject.subjectType() == WorkSubjectType.DIGEST
                && finished) {
            dataManager.load(Digest.class)
                    .id(subject.subjectId())
                    .optional()
                    .ifPresent(digest -> {
                        if (digest.getStatus() != DigestStatus.COMPLETED) {
                            digest.setStatus(DigestStatus.COMPLETED);
                            dataManager.save(digest);
                        }
                    });
        }

        if (article == null
                || (!ArticleCycleProcess.PROCESS_KEY.equals(processKey)
                        && !TranslationCycleProcess.PROCESS_KEY.equals(processKey))) {
            return article == null ? null : article.getState();
        }

        boolean translationCycle = TranslationCycleProcess.PROCESS_KEY.equals(processKey);
        ArticleState newState = article.getState();
        Membership newAssignee = article.getCurrentAssignee();
        if (current != null) {
            newState = stateOfActiveTask(processKey, current.taskDefinitionKey()).orElse(newState);
            newAssignee = assigneeForTask(processKey, article, subject.officeId(), current);
        } else if (finished) {
            Optional<ArticleState> endState = stateOfEndEvent(processKey, endActivityId);
            if (endState.isEmpty()) {
                log.warn("Article {} finished with unknown end activity {}", subject.subjectId(), endActivityId);
            } else {
                newState = endState.get();
            }
        }

        ArticleState oldState = article.getState();
        boolean stateChanged = newState != oldState;
        boolean assigneeChanged = !Objects.equals(idOf(newAssignee), idOf(article.getCurrentAssignee()));
        boolean becomingPublished =
                translationCycle && stateChanged && newState == ArticleState.PUBLISHED;
        if (stateChanged || assigneeChanged || (becomingPublished && article.getPublishedAt() == null)) {
            if (becomingPublished && article.getPublishedAt() == null) {
                article.setPublishedAt(timeSource.now().toOffsetDateTime());
            }
            article.setState(newState);
            article.setCurrentAssignee(newAssignee);
            Article saved = dataManager.save(article);
            if (stateChanged) {
                Map<String, Object> payload = new LinkedHashMap<>();
                payload.put("from", oldState == null ? null : oldState.getId());
                payload.put("to", newState == null ? null : newState.getId());
                eventLog.append(EventType.STATE_CHANGED, saved.getOffice(), saved, null, null, null, payload);
            }
            if (becomingPublished) {
                eventLog.append(EventType.PUBLISHED, saved.getOffice(), saved, null, null, null, null);
            }
            domainEventSsePublisher.publishArticleChanged(saved.getOffice(), saved);
        }
        return newState;
    }

    private static Optional<ArticleState> stateOfActiveTask(String processKey, String taskDefinitionKey) {
        if (TranslationCycleProcess.PROCESS_KEY.equals(processKey)) {
            return TranslationCycleProcess.stateOfActiveTask(taskDefinitionKey);
        }
        return ArticleCycleProcess.stateOfActiveTask(taskDefinitionKey);
    }

    private static Optional<ArticleState> stateOfEndEvent(String processKey, @Nullable String endActivityId) {
        if (TranslationCycleProcess.PROCESS_KEY.equals(processKey)) {
            return TranslationCycleProcess.stateOfEndEvent(endActivityId);
        }
        return ArticleCycleProcess.stateOfEndEvent(endActivityId);
    }

    private static int taskStagePriority(String processKey, String taskDefinitionKey) {
        if (TranslationCycleProcess.PROCESS_KEY.equals(processKey)) {
            return switch (taskDefinitionKey) {
                case TranslationCycleProcess.TASK_RELEASE -> 2;
                case TranslationCycleProcess.TASK_PROOFREAD -> 1;
                default -> -1;
            };
        }
        if (!ArticleCycleProcess.PROCESS_KEY.equals(processKey)) {
            return -1;
        }
        return switch (taskDefinitionKey) {
            case ArticleCycleProcess.TASK_RELEASE -> 4;
            case ArticleCycleProcess.TASK_VERIFY -> 3;
            case ArticleCycleProcess.TASK_REVIEW -> 2;
            case ArticleCycleProcess.TASK_DRAFT -> 1;
            case ArticleCycleProcess.TASK_WRITER -> 0;
            default -> -1;
        };
    }

    private Membership assigneeForTask(
            String processKey, @Nullable Article article, UUID officeId, EngineTask task) {
        if (ArticleCycleProcess.PROCESS_KEY.equals(processKey)
                && article != null
                && ArticleCycleProcess.TASK_DRAFT.equals(task.taskDefinitionKey())) {
            return article.getAuthor();
        }
        return resolveMembership(officeId, task.assignee());
    }

    private void upsertOpenAction(WorkSubjectRef subject,
                                  EditorialOffice office,
                                  String subjectTitle,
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
        action.setSubjectType(subject.subjectType());
        action.setSubjectId(subject.subjectId());
        action.setSubjectTitle(subjectTitle);
        action.setOffice(office);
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
        payload.put("subjectType", subject.subjectType().getId());
        payload.put("subjectId", subject.subjectId().toString());
        payload.put("subjectTitle", subjectTitle);
        Article article = subject.subjectType() == WorkSubjectType.ARTICLE
                ? dataManager.load(Article.class).id(subject.subjectId()).optional().orElse(null)
                : null;
        eventLog.append(EventType.ACTION_CREATED, office, article, null, "WorkAction", saved.getId(), payload);
    }

    private void closeFinishedActions(
            WorkSubjectType subjectType, UUID subjectId, Set<String> activeTaskIds, OffsetDateTime now) {
        List<WorkAction> open = dataManager.load(WorkAction.class)
                .query("select e from editlab_WorkAction e where e.subjectType = :subjectType "
                        + "and e.subjectId = :subjectId and e.status = :status")
                .parameter("subjectType", subjectType.getId())
                .parameter("subjectId", subjectId)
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

    private static boolean isOptimisticLockConflict(Throwable throwable) {
        Throwable current = throwable;
        while (current != null) {
            if (current instanceof OptimisticLockException
                    || current instanceof ObjectOptimisticLockingFailureException
                    || current instanceof org.eclipse.persistence.exceptions.OptimisticLockException) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    @Nullable
    private Membership resolveMembership(UUID officeId, @Nullable String assignee) {
        if (assignee == null || assignee.isBlank()) {
            return null;
        }
        UUID membershipId;
        try {
            membershipId = UUID.fromString(assignee);
        } catch (IllegalArgumentException e) {
            log.warn("Task assignee {} is not a membership id", assignee);
            return null;
        }
        return dataManager.load(Membership.class)
                .id(membershipId)
                .fetchPlan(builder -> builder.addFetchPlan(FetchPlan.BASE).add("office", FetchPlan.BASE))
                .optional()
                .filter(m -> m.getOffice() != null && m.getOffice().getId().equals(officeId))
                .orElse(null);
    }

    @Nullable
    private static UUID idOf(@Nullable Membership membership) {
        return membership == null ? null : membership.getId();
    }
}