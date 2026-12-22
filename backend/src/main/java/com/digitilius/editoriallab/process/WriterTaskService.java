// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticleState;
import com.digitilius.editoriallab.process.guard.TransitionRules;
import io.jmix.core.DataManager;
import io.jmix.core.FetchPlan;
import io.jmix.core.security.SystemAuthenticator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.stereotype.Service;

/**
 * Completes the open {@code tWriter} user task when the article leaves ASSIGNMENT for DRAFT, either after
 * agent text (6.14) or author take-over (6.8).
 */
@Service
public class WriterTaskService {

    private final EngineClient engineClient;
    private final DataManager dataManager;
    private final TaskProjection taskProjection;
    private final SystemAuthenticator systemAuthenticator;

    public WriterTaskService(EngineClient engineClient,
                             DataManager dataManager,
                             TaskProjection taskProjection,
                             SystemAuthenticator systemAuthenticator) {
        this.engineClient = engineClient;
        this.dataManager = dataManager;
        this.taskProjection = taskProjection;
        this.systemAuthenticator = systemAuthenticator;
    }

    /** Completes {@code tWriter} after agent work; requires a committed agent text version. */
    public void completeWriterTask(UUID articleId) {
        completeWriterTaskInternal(articleId, false);
    }

    /** Completes {@code tWriter} when the author takes over; no agent version required. */
    public void completeWriterTaskForTakeOver(UUID articleId) {
        completeWriterTaskInternal(articleId, true);
    }

    private void completeWriterTaskInternal(UUID articleId, boolean viaTakeOver) {
        systemAuthenticator.withSystem(() -> {
            Article article = loadArticle(articleId);
            if (article.getProcessInstanceId() == null) {
                throw new ProcessActionException(ProcessActionException.Reason.NOT_AVAILABLE,
                        "The article has no running process");
            }
            List<EngineTask> tasks =
                    engine(() -> engineClient.tasksOfProcessInstance(article.getProcessInstanceId()));
            Optional<EngineTask> writerTask = tasks.stream()
                    .filter(task -> ArticleCycleProcess.TASK_WRITER.equals(task.taskDefinitionKey()))
                    .findFirst();
            if (writerTask.isPresent()
                    && !TransitionRules.canLeaveAssignmentToDraft(article.getCurrentVersion(), viaTakeOver)) {
                throw new ProcessActionException(ProcessActionException.Reason.NOT_AVAILABLE,
                        "Agent text is required before leaving assignment");
            }
            if (writerTask.isEmpty()) {
                if (tasks.stream().anyMatch(task -> ArticleCycleProcess.TASK_DRAFT.equals(task.taskDefinitionKey()))
                        || article.getState() == ArticleState.DRAFT) {
                    return null;
                }
                throw new ProcessActionException(ProcessActionException.Reason.NOT_AVAILABLE,
                        "No writer task is open for this article");
            }
            try {
                engine(() -> {
                    engineClient.complete(writerTask.get().id(), Map.of());
                    return null;
                });
            } catch (EngineNotFoundException e) {
                throw new ProcessActionException(ProcessActionException.Reason.NOT_AVAILABLE,
                        "The writer task has already been completed");
            } catch (EngineConflictException e) {
                throw new ProcessActionException(ProcessActionException.Reason.TAKEN,
                        "The writer task is held by someone else");
            }
            taskProjection.reconcileArticle(articleId);
            return null;
        });
    }

    private Article loadArticle(UUID articleId) {
        return dataManager.load(Article.class)
                .id(articleId)
                .fetchPlan(builder -> builder.addFetchPlan(FetchPlan.BASE)
                        .add("office", FetchPlan.BASE)
                        .add("author", FetchPlan.BASE)
                        .add("currentVersion", FetchPlan.BASE))
                .one();
    }

    private static <T> T engine(Supplier<T> call) {
        try {
            return call.get();
        } catch (EngineConflictException | EngineNotFoundException e) {
            throw e;
        } catch (EngineException e) {
            throw new ProcessActionException(ProcessActionException.Reason.ENGINE_UNAVAILABLE,
                    "The process engine is unavailable, try again later");
        }
    }
}