// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticleState;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.TextVersion;
import com.digitilius.editoriallab.entity.VersionReason;
import com.digitilius.editoriallab.entity.WorkAction;
import com.digitilius.editoriallab.entity.WorkActionStatus;
import com.digitilius.editoriallab.entity.WorkActionType;
import com.digitilius.editoriallab.security.NotOfficeMemberException;
import com.digitilius.editoriallab.service.ArticleNotFoundException;
import com.digitilius.editoriallab.service.ArticleService;
import com.digitilius.editoriallab.service.MembershipService;
import com.digitilius.editoriallab.service.VersionService;
import io.jmix.core.DataManager;
import io.jmix.core.FetchPlan;
import io.jmix.core.security.SystemAuthenticator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * The action panel of an article and step-1.7 actions on article-cycle v2: {@code submit} by the author
 * ({@code tDraft}), {@code close-meaning} and {@code return} by an editor ({@code tReview}). Tasks
 * {@code tVerify} and {@code tRelease} project to the core but have no panel buttons until step 5.7.
 *
 * <p>An editor takes the review task from the pool implicitly with the first action (claim); when
 * another editor already holds it, the action is refused with {@link ProcessActionException.Reason#TAKEN}.
 * After a successful complete the projection runs synchronously; when the engine has only external jobs
 * or later user tasks, the open action may be absent and the panel has no buttons.
 *
 * <p>Interim behaviour (between user tasks and wave jobs):
 * <table>
 *   <caption>Engine position vs panel after synchronous projection</caption>
 *   <tr><th>Moment</th><th>Article state</th><th>Open action</th><th>Buttons</th></tr>
 *   <tr><td>After submit</td><td>DRAFT</td><td>none</td><td>none</td></tr>
 *   <tr><td>After wave 1 (tReview active)</td><td>REVIEW</td><td>review (pool)</td><td>close-meaning, return</td></tr>
 *   <tr><td>After close-meaning</td><td>REVIEW</td><td>none</td><td>none</td></tr>
 *   <tr><td>After wave 2 (tVerify active)</td><td>MEANING_CLOSED</td><td>close_meaning (pool)</td><td>none</td></tr>
 *   <tr><td>On tRelease</td><td>READY_TO_RELEASE</td><td>release</td><td>none</td></tr>
 * </table>
 */
@Service
public class ArticleActionService {

    public static final String SUBMIT = "submit";
    public static final String CLOSE_MEANING = "close-meaning";
    public static final String RETURN = "return";

    private static final Logger log = LoggerFactory.getLogger(ArticleActionService.class);

    /** A button of the panel. */
    public record Button(String action, String label, boolean enabled, boolean requiresReason) {
    }

    /** The panel of an article for one member. */
    public record Panel(Article article, @Nullable WorkAction openAction, List<Button> buttons) {
    }

    private final ArticleService articleService;
    private final MembershipService membershipService;
    private final VersionService versionService;
    private final EngineClient engineClient;
    private final TaskProjection taskProjection;
    private final DataManager dataManager;
    private final SystemAuthenticator systemAuthenticator;

    public ArticleActionService(ArticleService articleService,
                                MembershipService membershipService,
                                VersionService versionService,
                                EngineClient engineClient,
                                TaskProjection taskProjection,
                                DataManager dataManager,
                                SystemAuthenticator systemAuthenticator) {
        this.articleService = articleService;
        this.membershipService = membershipService;
        this.versionService = versionService;
        this.engineClient = engineClient;
        this.taskProjection = taskProjection;
        this.dataManager = dataManager;
        this.systemAuthenticator = systemAuthenticator;
    }

    /**
     * The panel as the member sees it.
     *
     * @throws ArticleNotFoundException when the article does not exist or is not visible to the caller
     */
    public Panel panel(UUID articleId, UUID userId) {
        Article article = visibleArticle(articleId);
        Optional<Membership> caller = membershipService.findActiveMembership(userId, article.getOffice().getId());
        WorkAction open = openAction(articleId).orElse(null);
        Article fresh = loadArticle(articleId);
        return new Panel(fresh, open, buttons(fresh, open, caller.orElse(null)));
    }

    /**
     * Performs a panel action and returns the new panel.
     *
     * @throws ArticleNotFoundException when the article is not visible to the caller
     * @throws NotOfficeMemberException when the caller has no active membership in the office
     * @throws ProcessActionException when the action does not fit the current task
     */
    public Panel perform(UUID articleId, UUID userId, String action, @Nullable String comment) {
        Article article = visibleArticle(articleId);
        UUID officeId = article.getOffice().getId();
        Membership caller = membershipService.findActiveMembership(userId, officeId)
                .orElseThrow(NotOfficeMemberException::new);
        WorkAction open = openAction(articleId)
                .orElseThrow(() -> new ProcessActionException(ProcessActionException.Reason.NOT_AVAILABLE,
                        "The article has no open action"));
        EngineTask task = engine(() -> engineClient.getTask(open.getTaskId())).orElse(null);
        if (task == null) {
            reconcileQuietly(articleId);
            throw new ProcessActionException(ProcessActionException.Reason.NOT_AVAILABLE,
                    "The action has already been completed");
        }
        String callerId = caller.getId().toString();
        switch (action) {
            case SUBMIT -> {
                requireTask(task, ArticleCycleProcess.TASK_DRAFT, action);
                if (!callerId.equals(task.assignee())) {
                    throw new ProcessActionException(ProcessActionException.Reason.NOT_ASSIGNEE,
                            "Only the author of the draft can submit it");
                }
                commitHandedOverText(article, comment);
                complete(task, Map.of());
            }
            case CLOSE_MEANING, RETURN -> {
                requireTask(task, ArticleCycleProcess.TASK_REVIEW, action);
                membershipService.requireRole(userId, officeId, MembershipRole.EDITOR);
                if (claimIfFree(task, callerId)) {
                    // The return comment belongs only to the subsequent editor-to-author handover.
                    recordHandoverToEditor(article, caller, RETURN.equals(action) ? null : comment);
                }
                complete(task, Map.of(ArticleCycleProcess.VAR_REVIEW_DECISION,
                        CLOSE_MEANING.equals(action) ? "closeMeaning" : "return"));
                if (RETURN.equals(action)) {
                    recordHandoverToAuthor(article, caller, comment);
                }
            }
            default -> throw new ProcessActionException(ProcessActionException.Reason.NOT_AVAILABLE,
                    "Action " + action + " is not available in this process");
        }
        reconcileQuietly(articleId);
        return panel(articleId, userId);
    }

    private void commitHandedOverText(Article article, @Nullable String comment) {
        Article fresh = loadArticle(article.getId());
        // A plain version of the submitted text, only when the draft changed since the last version.
        if (Boolean.TRUE.equals(fresh.getWorkingDraftDirty())) {
            versionService.commit(article.getId(), VersionReason.MANUAL, null, null, comment);
        }
    }

    /**
     * @return true when this call took the task from the pool, so the editor became its recipient
     */
    private boolean claimIfFree(EngineTask task, String callerId) {
        if (task.assignee() == null) {
            try {
                engine(() -> {
                    engineClient.claim(task.id(), callerId);
                    return null;
                });
            } catch (EngineConflictException e) {
                throw new ProcessActionException(ProcessActionException.Reason.TAKEN,
                        "Another editor has already taken this review");
            }
            return true;
        } else if (!task.assignee().equals(callerId)) {
            throw new ProcessActionException(ProcessActionException.Reason.TAKEN,
                    "Another editor has already taken this review");
        }
        return false;
    }

    /** Handover version "author to editor" once the editor who takes the review is known. */
    private void recordHandoverToEditor(Article article, Membership editor, @Nullable String comment) {
        Article fresh = loadArticle(article.getId());
        UUID authorId = fresh.getAuthor().getId();
        if (fresh.getCurrentVersion() == null) {
            // Submit records no version when the draft was never changed; the handover is then the first one.
            versionService.commitHandover(article.getId(), authorId, editor.getId(), comment);
            return;
        }
        // Only the check runs as system; the version is committed as the editor.
        boolean recorded = systemAuthenticator.withSystem(() -> hasHandoverTo(article.getId(), editor.getId()));
        if (!recorded) {
            versionService.commitHandover(article.getId(), authorId, editor.getId(), comment);
        }
    }

    /** Handover version "editor to author" when the review returns the text to the author. */
    private void recordHandoverToAuthor(Article article, Membership editor, @Nullable String comment) {
        Article fresh = loadArticle(article.getId());
        versionService.commitHandover(article.getId(), editor.getId(), fresh.getAuthor().getId(), comment);
    }

    private boolean hasHandoverTo(UUID articleId, UUID toMembershipId) {
        return !dataManager.load(TextVersion.class)
                .query("select v from editlab_TextVersion v where v.article.id = :articleId and v.reason = :reason "
                        + "and v.handoverTo.id = :to")
                .parameter("articleId", articleId)
                .parameter("reason", VersionReason.HANDOVER.getId())
                .parameter("to", toMembershipId)
                .maxResults(1)
                .list()
                .isEmpty();
    }

    private void complete(EngineTask task, Map<String, String> variables) {
        try {
            engine(() -> {
                engineClient.complete(task.id(), variables);
                return null;
            });
        } catch (EngineNotFoundException e) {
            throw new ProcessActionException(ProcessActionException.Reason.NOT_AVAILABLE,
                    "The action has already been completed");
        } catch (EngineConflictException e) {
            throw new ProcessActionException(ProcessActionException.Reason.TAKEN, "The task is held by someone else");
        }
    }

    private static void requireTask(EngineTask task, String taskDefinitionKey, String action) {
        if (!taskDefinitionKey.equals(task.taskDefinitionKey())) {
            throw new ProcessActionException(ProcessActionException.Reason.NOT_AVAILABLE,
                    "Action " + action + " is not available in the current step");
        }
    }

    private static <T> T engine(java.util.function.Supplier<T> call) {
        try {
            return call.get();
        } catch (EngineConflictException | EngineNotFoundException e) {
            throw e;
        } catch (EngineException e) {
            throw new ProcessActionException(ProcessActionException.Reason.ENGINE_UNAVAILABLE,
                    "The process engine is unavailable, try again later");
        }
    }

    private void reconcileQuietly(UUID articleId) {
        try {
            taskProjection.reconcileArticle(articleId);
        } catch (EngineException e) {
            log.warn("Article {} not reconciled after an action: {}", articleId, e.getMessage());
        }
    }

    private List<Button> buttons(Article article, @Nullable WorkAction open, @Nullable Membership caller) {
        List<Button> buttons = new ArrayList<>();
        if (open == null || caller == null) {
            return buttons;
        }
        UUID holder = open.getMembership() == null ? null : open.getMembership().getId();
        if (article.getState() == ArticleState.DRAFT && open.getActionType() == WorkActionType.SELF_CHECK) {
            buttons.add(new Button(SUBMIT, "Сдать редактору", Objects.equals(holder, caller.getId()), false));
        } else if (article.getState() == ArticleState.REVIEW && open.getActionType() == WorkActionType.REVIEW) {
            boolean editor = caller.getRole() == MembershipRole.EDITOR;
            boolean free = holder == null || holder.equals(caller.getId());
            buttons.add(new Button(CLOSE_MEANING, "Смысл закрыт", editor && free, false));
            buttons.add(new Button(RETURN, "Вернуть автору", editor && free, false));
        }
        return buttons;
    }

    private Article visibleArticle(UUID articleId) {
        Article article = articleService.get(articleId).orElseThrow(() -> new ArticleNotFoundException(articleId));
        return systemAuthenticator.withSystem(() -> dataManager.load(Article.class)
                .id(article.getId())
                .fetchPlan(builder -> builder.addFetchPlan(FetchPlan.BASE).add("office", FetchPlan.BASE))
                .one());
    }

    private Article loadArticle(UUID articleId) {
        return systemAuthenticator.withSystem(() -> dataManager.load(Article.class)
                .id(articleId)
                .fetchPlan(builder -> builder.addFetchPlan(FetchPlan.BASE)
                        .add("office", FetchPlan.BASE)
                        .add("currentVersion", FetchPlan.BASE)
                        .add("currentAssignee", b -> b.addFetchPlan(FetchPlan.BASE).add("user", FetchPlan.BASE)))
                .one());
    }

    private Optional<WorkAction> openAction(UUID articleId) {
        return systemAuthenticator.withSystem(() -> dataManager.load(WorkAction.class)
                .query("select e from editlab_WorkAction e where e.article.id = :articleId and e.status = :status "
                        + "order by e.createdAt desc")
                .parameter("articleId", articleId)
                .parameter("status", WorkActionStatus.OPEN.getId())
                .fetchPlan(builder -> builder.addFetchPlan(FetchPlan.BASE).add("membership", FetchPlan.BASE))
                .maxResults(1)
                .optional());
    }
}
