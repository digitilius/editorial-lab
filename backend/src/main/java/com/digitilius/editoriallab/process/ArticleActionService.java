// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.AuthorKind;
import com.digitilius.editoriallab.entity.ArticleState;
import com.digitilius.editoriallab.entity.EventType;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.ReleaseDecision;
import com.digitilius.editoriallab.entity.TextVersion;
import com.digitilius.editoriallab.entity.VersionReason;
import com.digitilius.editoriallab.entity.WorkAction;
import com.digitilius.editoriallab.entity.WorkActionStatus;
import com.digitilius.editoriallab.entity.WorkActionType;
import com.digitilius.editoriallab.process.guard.Blocker;
import com.digitilius.editoriallab.process.guard.FindingGuard;
import com.digitilius.editoriallab.process.guard.GuardOverride;
import com.digitilius.editoriallab.process.guard.GuardResult;
import com.digitilius.editoriallab.process.guard.GuardedTransition;
import com.digitilius.editoriallab.security.NotOfficeMemberException;
import com.digitilius.editoriallab.service.ArticleNotFoundException;
import com.digitilius.editoriallab.service.ArticleService;
import com.digitilius.editoriallab.service.DraftConflictException;
import com.digitilius.editoriallab.service.EventLog;
import com.digitilius.editoriallab.service.MembershipService;
import com.digitilius.editoriallab.service.VersionService;
import io.jmix.core.DataManager;
import io.jmix.core.FetchPlan;
import io.jmix.core.TimeSource;
import io.jmix.core.security.SystemAuthenticator;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.lang.Nullable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

/**
 * The action panel of an article and step-1.7/5.7/5.8 actions on article-cycle v2.
 *
 * <p>An editor takes pool tasks implicitly with the first action (claim); when another editor already
 * holds it, the action is refused with {@link ProcessActionException.Reason#TAKEN}. Guarded transitions
 * are evaluated in the core before {@code claim} / {@code complete} on the engine.
 */
@Service
public class ArticleActionService {

    public static final String SUBMIT = "submit";
    public static final String CLOSE_MEANING = "close-meaning";
    public static final String RETURN = "return";
    public static final String READY = "ready";
    public static final String PUBLISH = "publish";
    public static final String REJECT = "reject";
    public static final String TAKE_OVER = "take-over";
    public static final String APPROVE = "approve";

    private static final Logger log = LoggerFactory.getLogger(ArticleActionService.class);

    /** A button of the panel. */
    public record Button(
            String action,
            String label,
            boolean enabled,
            boolean requiresReason,
            boolean canOverride) {
    }

    /** The panel of an article for one member. */
    public record Panel(
            Article article,
            @Nullable WorkAction openAction,
            List<Blocker> blockers,
            List<Button> buttons) {
    }

    private final ArticleService articleService;
    private final MembershipService membershipService;
    private final VersionService versionService;
    private final EngineClient engineClient;
    private final TaskProjection taskProjection;
    private final DataManager dataManager;
    private final SystemAuthenticator systemAuthenticator;
    private final FindingGuard findingGuard;
    private final EventLog eventLog;
    private final TimeSource timeSource;
    private final WriterTaskService writerTaskService;
    private final ProcessDefinitionKeyResolver processDefinitionKeyResolver;

    public ArticleActionService(ArticleService articleService,
                                MembershipService membershipService,
                                VersionService versionService,
                                EngineClient engineClient,
                                TaskProjection taskProjection,
                                DataManager dataManager,
                                SystemAuthenticator systemAuthenticator,
                                FindingGuard findingGuard,
                                EventLog eventLog,
                                TimeSource timeSource,
                                WriterTaskService writerTaskService,
                                ProcessDefinitionKeyResolver processDefinitionKeyResolver) {
        this.articleService = articleService;
        this.membershipService = membershipService;
        this.versionService = versionService;
        this.engineClient = engineClient;
        this.taskProjection = taskProjection;
        this.dataManager = dataManager;
        this.systemAuthenticator = systemAuthenticator;
        this.findingGuard = findingGuard;
        this.eventLog = eventLog;
        this.timeSource = timeSource;
        this.writerTaskService = writerTaskService;
        this.processDefinitionKeyResolver = processDefinitionKeyResolver;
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
        GuardResult guard = guardForOpenTask(fresh, open, articleId);
        return new Panel(
                fresh,
                open,
                guard.blockers(),
                buttons(fresh, open, caller.orElse(null), guard));
    }

    /**
     * Performs a panel action and returns the new panel.
     *
     * @throws ArticleNotFoundException when the article is not visible to the caller
     * @throws NotOfficeMemberException when the caller has no active membership in the office
     * @throws ProcessActionException when the action does not fit the current task
     */
    public Panel perform(
            UUID articleId,
            UUID userId,
            String action,
            @Nullable String comment,
            @Nullable String reason,
            boolean overrideRequested) {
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
        ArticleState stateBefore = article.getState();
        List<Blocker> overrideBlockers = List.of();
        boolean overrideUsed = false;
        String processKey = resolveProcessDefinitionKeyQuiet(article).orElse(ArticleCycleProcess.PROCESS_KEY);
        Optional<GuardedTransition> transition =
                GuardedTransition.forPerform(processKey, action, task.taskDefinitionKey());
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
            case RETURN -> {
                if (TranslationCycleProcess.PROCESS_KEY.equals(processKey)) {
                    performTranslationReturn(article, task, caller, callerId, userId, officeId, comment);
                    break;
                }
                requireTask(task, ArticleCycleProcess.TASK_REVIEW, action);
                membershipService.requireRole(userId, officeId, MembershipRole.EDITOR);
                if (transition.isPresent()) {
                    overrideUsed = enforceGuardOrOverride(
                            transition.get(), articleId, userId, officeId, caller, reason, overrideRequested);
                    if (overrideUsed) {
                        overrideBlockers = findingGuard.evaluate(articleId, transition.get()).blockers();
                    }
                }
                if (claimIfFree(task, callerId)) {
                    recordHandoverToEditor(article, caller, null);
                }
                complete(task, Map.of(ArticleCycleProcess.VAR_REVIEW_DECISION, "return"));
                recordHandoverToAuthor(article, caller, comment);
            }
            case CLOSE_MEANING -> {
                requireTask(task, ArticleCycleProcess.TASK_REVIEW, action);
                membershipService.requireRole(userId, officeId, MembershipRole.EDITOR);
                if (transition.isPresent()) {
                    overrideUsed = enforceGuardOrOverride(
                            transition.get(), articleId, userId, officeId, caller, reason, overrideRequested);
                    if (overrideUsed) {
                        overrideBlockers = findingGuard.evaluate(articleId, transition.get()).blockers();
                    }
                }
                if (claimIfFree(task, callerId)) {
                    recordHandoverToEditor(article, caller, RETURN.equals(action) ? null : comment);
                }
                complete(task, Map.of(ArticleCycleProcess.VAR_REVIEW_DECISION, "closeMeaning"));
            }
            case APPROVE -> {
                if (!TranslationCycleProcess.PROCESS_KEY.equals(processKey)) {
                    throw new ProcessActionException(ProcessActionException.Reason.NOT_AVAILABLE,
                            "Action " + action + " is not available in this process");
                }
                membershipService.requireRole(userId, officeId, MembershipRole.EDITOR);
                if (TranslationCycleProcess.TASK_PROOFREAD.equals(task.taskDefinitionKey())) {
                    overrideUsed = enforceGuardOrOverride(
                            GuardedTransition.PROOFREAD_APPROVE,
                            articleId,
                            userId,
                            officeId,
                            caller,
                            reason,
                            overrideRequested);
                    if (overrideUsed) {
                        overrideBlockers =
                                findingGuard.evaluate(articleId, GuardedTransition.PROOFREAD_APPROVE).blockers();
                    }
                    claimIfFree(task, callerId);
                    complete(task, Map.of(TranslationCycleProcess.VAR_PROOFREAD_DECISION, "approve"));
                } else if (TranslationCycleProcess.TASK_RELEASE.equals(task.taskDefinitionKey())) {
                    overrideUsed = enforceGuardOrOverride(
                            GuardedTransition.RELEASE_APPROVE,
                            articleId,
                            userId,
                            officeId,
                            caller,
                            reason,
                            overrideRequested);
                    if (overrideUsed) {
                        overrideBlockers =
                                findingGuard.evaluate(articleId, GuardedTransition.RELEASE_APPROVE).blockers();
                    }
                    claimIfFree(task, callerId);
                    complete(task, Map.of(TranslationCycleProcess.VAR_RELEASE_DECISION, "approve"));
                } else {
                    throw new ProcessActionException(ProcessActionException.Reason.NOT_AVAILABLE,
                            "Action " + action + " is not available in the current step");
                }
            }
            case READY -> {
                requireTask(task, ArticleCycleProcess.TASK_VERIFY, action);
                membershipService.requireRole(userId, officeId, MembershipRole.EDITOR);
                overrideUsed = enforceGuardOrOverride(
                        GuardedTransition.READY, articleId, userId, officeId, caller, reason, overrideRequested);
                if (overrideUsed) {
                    overrideBlockers = findingGuard.evaluate(articleId, GuardedTransition.READY).blockers();
                }
                claimIfFree(task, callerId);
                complete(task, Map.of());
                recordReleaseDecision(article, caller, overrideUsed ? reason : comment);
            }
            case PUBLISH -> {
                if (TranslationCycleProcess.PROCESS_KEY.equals(processKey)) {
                    throw new ProcessActionException(ProcessActionException.Reason.NOT_AVAILABLE,
                            "Action " + action + " is not available in this process");
                }
                requireTask(task, ArticleCycleProcess.TASK_RELEASE, action);
                membershipService.requireRole(userId, officeId, MembershipRole.EDITOR);
                enforceGuardOrOverride(
                        GuardedTransition.PUBLISH, articleId, userId, officeId, caller, reason, overrideRequested);
                Article fresh = loadArticle(articleId);
                if (Boolean.TRUE.equals(fresh.getWorkingDraftDirty())) {
                    throw new DraftConflictException(DraftConflictException.Reason.DRAFT_DIRTY);
                }
                claimIfFree(task, callerId);
                complete(task, Map.of());
                publishArticle(article, caller);
            }
            case REJECT -> {
                membershipService.requireRole(userId, officeId, MembershipRole.EDITOR);
                GuardOverride.validateNonBlankReason(reason, "Reject reason is required");
                if (ArticleCycleProcess.TASK_DRAFT.equals(task.taskDefinitionKey())) {
                    correlateRejectFromDraft(officeId, articleId);
                } else if (ArticleCycleProcess.TASK_REVIEW.equals(task.taskDefinitionKey())) {
                    claimIfFree(task, callerId);
                    complete(task, Map.of(ArticleCycleProcess.VAR_REVIEW_DECISION, "reject"));
                } else {
                    throw new ProcessActionException(ProcessActionException.Reason.NOT_AVAILABLE,
                            "Action " + action + " is not available in the current step");
                }
                recordRejection(article, caller, stateBefore, reason);
            }
            case TAKE_OVER -> {
                requireArticleAuthor(articleId, caller);
                requireTask(task, ArticleCycleProcess.TASK_WRITER, action);
                writerTaskService.completeWriterTaskForTakeOver(articleId);
                recordTakeOverStateChange(article, caller);
            }
            default -> throw new ProcessActionException(ProcessActionException.Reason.NOT_AVAILABLE,
                    "Action " + action + " is not available in this process");
        }
        if (overrideUsed) {
            recordOverrideStateChange(
                    article,
                    caller,
                    stateBefore,
                    transition.orElseThrow().targetArticleState(),
                    action,
                    reason,
                    overrideBlockers);
        }
        reconcileQuietly(articleId);
        return panel(articleId, userId);
    }

    /**
     * @return true when an override with non-empty blockers was applied
     */
    private boolean enforceGuardOrOverride(
            GuardedTransition transition,
            UUID articleId,
            UUID userId,
            UUID officeId,
            Membership caller,
            @Nullable String reason,
            boolean overrideRequested) {
        GuardResult result = findingGuard.evaluate(articleId, transition);
        if (result.blockers().isEmpty()) {
            return false;
        }
        if (!overrideRequested) {
            throw new TransitionBlockedException(result.blockers());
        }
        membershipService.requireRole(userId, officeId, MembershipRole.EDITOR);
        GuardOverride.validateOverrideReason(reason);
        if (!GuardOverride.canOverride(transition, caller.getRole(), result)) {
            throw new TransitionBlockedException(result.blockers());
        }
        return true;
    }

    private void recordReleaseDecision(Article article, Membership editor, @Nullable String comment) {
        Article fresh = loadArticle(article.getId());
        TextVersion version = fresh.getCurrentVersion();
        if (version == null) {
            throw new IllegalStateException("Release decision requires a committed text version");
        }
        ReleaseDecision decision = dataManager.create(ReleaseDecision.class);
        decision.setArticle(fresh);
        decision.setOffice(fresh.getOffice());
        decision.setDecidedBy(editor);
        decision.setDecidedAt(timeSource.now().toOffsetDateTime());
        decision.setTextVersion(version);
        decision.setComment(comment);
        dataManager.save(decision);
    }

    private void recordOverrideStateChange(
            Article article,
            Membership actor,
            ArticleState from,
            ArticleState to,
            String panelAction,
            String reason,
            List<Blocker> blockers) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("from", from == null ? null : from.getId());
        payload.put("to", to.getId());
        payload.put("override", true);
        payload.put("reason", reason);
        payload.put("action", panelAction);
        payload.put("blockers", blockers.stream().map(Blocker::title).toList());
        Article fresh = loadArticle(article.getId());
        eventLog.append(
                EventType.STATE_CHANGED,
                fresh.getOffice(),
                fresh,
                actor,
                null,
                null,
                payload);
    }

    private void publishArticle(Article article, Membership actor) {
        Article fresh = loadArticle(article.getId());
        fresh.setPublishedAt(timeSource.now().toOffsetDateTime());
        Article saved = dataManager.save(fresh);
        eventLog.append(EventType.PUBLISHED, saved.getOffice(), saved, actor, null, null, null);
    }

    private void requireArticleAuthor(UUID articleId, Membership caller) {
        Article withAuthor = systemAuthenticator.withSystem(() -> dataManager.load(Article.class)
                .id(articleId)
                .fetchPlan(builder -> builder.addFetchPlan(FetchPlan.BASE).add("author", FetchPlan.BASE))
                .one());
        if (!Objects.equals(caller.getId(), withAuthor.getAuthor().getId())) {
            throw new AccessDeniedException("Only the article author can take over the writing task");
        }
    }

    private void recordTakeOverStateChange(Article article, Membership actor) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("from", ArticleState.ASSIGNMENT.getId());
        payload.put("to", ArticleState.DRAFT.getId());
        payload.put("action", TAKE_OVER);
        Article fresh = loadArticle(article.getId());
        eventLog.append(
                EventType.STATE_CHANGED,
                fresh.getOffice(),
                fresh,
                actor,
                null,
                null,
                payload);
    }

    private void recordRejection(Article article, Membership actor, ArticleState from, String reason) {
        Article fresh = loadArticle(article.getId());
        fresh.setRejectReason(reason);
        fresh.setRejectedBy(actor);
        Article saved = dataManager.save(fresh);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("reason", reason);
        payload.put("from", from == null ? null : from.getId());
        eventLog.append(EventType.REJECTED, saved.getOffice(), saved, actor, null, null, payload);
    }

    private void correlateRejectFromDraft(UUID officeId, UUID articleId) {
        MessageCorrelationResult result = engine(() -> engineClient.correlateMessage(
                officeId.toString(),
                articleId.toString(),
                ArticleCycleProcess.MESSAGE_REJECT_REQUESTED,
                Map.of()));
        if (result != MessageCorrelationResult.DELIVERED) {
            throw new ProcessActionException(ProcessActionException.Reason.NOT_AVAILABLE,
                    "Reject is not available for this article in the process engine");
        }
    }

    private GuardResult guardForOpenTask(Article article, @Nullable WorkAction open, UUID articleId) {
        if (open == null || open.getTaskDefinitionKey() == null) {
            return GuardResult.empty();
        }
        String processKey =
                resolveProcessDefinitionKeyQuiet(article).orElse(ArticleCycleProcess.PROCESS_KEY);
        return GuardedTransition.forOpenTask(processKey, open.getTaskDefinitionKey())
                .map(transition -> findingGuard.evaluate(articleId, transition))
                .orElse(GuardResult.empty());
    }

    private void performTranslationReturn(
            Article article,
            EngineTask task,
            Membership caller,
            String callerId,
            UUID userId,
            UUID officeId,
            @Nullable String comment) {
        membershipService.requireRole(userId, officeId, MembershipRole.EDITOR);
        if (TranslationCycleProcess.TASK_PROOFREAD.equals(task.taskDefinitionKey())) {
            claimIfFree(task, callerId);
            // Store the editor note before completing: translation.revise may start right after complete.
            recordEditorReturnToAuthor(article, caller, comment);
            complete(task, Map.of(TranslationCycleProcess.VAR_PROOFREAD_DECISION, "return"));
        } else if (TranslationCycleProcess.TASK_RELEASE.equals(task.taskDefinitionKey())) {
            claimIfFree(task, callerId);
            if (comment != null && !comment.isBlank()) {
                recordEditorReturnToAuthor(article, caller, comment);
            }
            complete(task, Map.of(TranslationCycleProcess.VAR_RELEASE_DECISION, "return"));
        } else {
            throw new ProcessActionException(ProcessActionException.Reason.NOT_AVAILABLE,
                    "Action return is not available in the current step");
        }
    }

    /**
     * Records the editor's return note as a HUMAN HANDOVER {@link TextVersion} so that
     * {@code translation.revise} can read it. Unlike {@code VersionService.commitHandover}, this copies the
     * current committed version (not the working draft, which may still be the empty initial document for a
     * translation) and attributes the version to the acting editor membership rather than the security
     * principal. The current version pointer is left unchanged so wave check runs stay attached to it.
     */
    private void recordEditorReturnToAuthor(Article article, Membership editor, @Nullable String comment) {
        if (comment == null || comment.isBlank()) {
            return;
        }
        String note = comment.strip();
        if (note.length() > 255) {
            note = note.substring(0, 255);
        }
        String storedNote = note;
        systemAuthenticator.withSystem(() -> {
            Article fresh = dataManager.load(Article.class)
                    .id(article.getId())
                    .fetchPlan(builder -> builder.addFetchPlan(FetchPlan.BASE)
                            .add("office", FetchPlan.BASE)
                            .add("author", FetchPlan.BASE)
                            .add("currentVersion", FetchPlan.BASE))
                    .one();
            TextVersion current = fresh.getCurrentVersion();
            String document;
            String plainText;
            String hash;
            if (current != null) {
                document = current.getDocument();
                plainText = current.getPlainText();
                hash = current.getHash();
            } else {
                document = fresh.getWorkingDraft();
                if (document == null || document.isBlank()) {
                    return null;
                }
                plainText = "";
                hash = "0".repeat(64);
            }
            Integer maxNumber = dataManager.loadValue(
                            "select max(v.number) from editlab_TextVersion v where v.article.id = :id",
                            Integer.class)
                    .parameter("id", fresh.getId())
                    .optional()
                    .orElse(null);
            TextVersion version = dataManager.create(TextVersion.class);
            version.setArticle(fresh);
            version.setOffice(fresh.getOffice());
            version.setNumber(maxNumber == null ? 1 : maxNumber + 1);
            version.setDocument(document);
            version.setPlainText(plainText == null ? "" : plainText);
            version.setHash(hash);
            version.setReason(VersionReason.HANDOVER);
            version.setAuthorKind(AuthorKind.HUMAN);
            version.setCommittedBy(editor);
            version.setHandoverFrom(editor);
            if (fresh.getAuthor() != null) {
                version.setHandoverTo(fresh.getAuthor());
            }
            version.setComment(storedNote);
            dataManager.save(version);
            return null;
        });
    }

    private Optional<String> resolveProcessDefinitionKeyQuiet(Article article) {
        String processInstanceId = article.getProcessInstanceId();
        if (processInstanceId == null || processInstanceId.isBlank()) {
            return Optional.empty();
        }
        try {
            return processDefinitionKeyResolver.resolve(processInstanceId);
        } catch (EngineException e) {
            log.warn(
                    "Cannot resolve process definition key for article {}: {}",
                    article.getId(),
                    e.getMessage());
            return Optional.empty();
        }
    }

    private void commitHandedOverText(Article article, @Nullable String comment) {
        Article fresh = loadArticle(article.getId());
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

    private void recordHandoverToEditor(Article article, Membership editor, @Nullable String comment) {
        Article fresh = loadArticle(article.getId());
        UUID authorId = fresh.getAuthor().getId();
        if (fresh.getCurrentVersion() == null) {
            versionService.commitHandover(article.getId(), authorId, editor.getId(), comment);
            return;
        }
        boolean recorded = systemAuthenticator.withSystem(() -> hasHandoverTo(article.getId(), editor.getId()));
        if (!recorded) {
            versionService.commitHandover(article.getId(), authorId, editor.getId(), comment);
        }
    }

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

    private List<Button> buttons(
            Article article,
            @Nullable WorkAction open,
            @Nullable Membership caller,
            GuardResult guard) {
        List<Button> buttons = new ArrayList<>();
        if (open == null || caller == null) {
            return buttons;
        }
        Optional<String> processKey = resolveProcessDefinitionKeyQuiet(article);
        if (processKey.isPresent() && TranslationCycleProcess.PROCESS_KEY.equals(processKey.get())) {
            return translationButtons(open, caller, guard);
        }
        UUID holder = open.getMembership() == null ? null : open.getMembership().getId();
        boolean editor = caller.getRole() == MembershipRole.EDITOR;
        boolean free = holder == null || holder.equals(caller.getId());
        if (article.getState() == ArticleState.ASSIGNMENT
                && open.getActionType() == WorkActionType.WRITE) {
            boolean isAuthor = Objects.equals(caller.getId(), article.getAuthor().getId());
            if (isAuthor) {
                buttons.add(new Button(TAKE_OVER, "Напишу сам", true, false, false));
            }
        } else if (article.getState() == ArticleState.DRAFT && open.getActionType() == WorkActionType.SELF_CHECK) {
            buttons.add(new Button(SUBMIT, "Сдать редактору", Objects.equals(holder, caller.getId()), false, false));
            buttons.add(new Button(REJECT, "Отклонить", editor, true, false));
        } else if (article.getState() == ArticleState.REVIEW && open.getActionType() == WorkActionType.REVIEW) {
            buttons.add(new Button(
                    CLOSE_MEANING,
                    "Смысл закрыт",
                    editor && free,
                    false,
                    GuardOverride.canOverride(GuardedTransition.CLOSE_MEANING, caller.getRole(), guard)));
            buttons.add(new Button(RETURN, "Вернуть автору", editor && free, false, false));
            buttons.add(new Button(REJECT, "Отклонить", editor && free, true, false));
        } else if (article.getState() == ArticleState.MEANING_CLOSED
                && open.getActionType() == WorkActionType.CLOSE_MEANING) {
            buttons.add(new Button(
                    READY,
                    "Готов к выпуску",
                    editor && free,
                    false,
                    GuardOverride.canOverride(GuardedTransition.READY, caller.getRole(), guard)));
        } else if (article.getState() == ArticleState.READY_TO_RELEASE
                && open.getActionType() == WorkActionType.RELEASE) {
            buttons.add(new Button(PUBLISH, "Опубликовать", editor && free, false, false));
        }
        return buttons;
    }

    private List<Button> translationButtons(WorkAction open, Membership caller, GuardResult guard) {
        List<Button> buttons = new ArrayList<>();
        UUID holder = open.getMembership() == null ? null : open.getMembership().getId();
        boolean editor = caller.getRole() == MembershipRole.EDITOR;
        boolean free = holder == null || holder.equals(caller.getId());
        if (open.getActionType() == WorkActionType.PROOFREAD) {
            buttons.add(new Button(
                    APPROVE,
                    "К выпуску",
                    editor && free,
                    false,
                    GuardOverride.canOverride(GuardedTransition.PROOFREAD_APPROVE, caller.getRole(), guard)));
            buttons.add(new Button(RETURN, "На доработку", editor && free, false, false));
        } else if (open.getActionType() == WorkActionType.RELEASE) {
            buttons.add(new Button(
                    APPROVE,
                    "Опубликовать",
                    editor && free,
                    false,
                    GuardOverride.canOverride(GuardedTransition.RELEASE_APPROVE, caller.getRole(), guard)));
            buttons.add(new Button(RETURN, "На вычитку", editor && free, false, false));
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
                        .add("author", FetchPlan.BASE)
                        .add("currentVersion", FetchPlan.BASE)
                        .add("currentAssignee", b -> b.addFetchPlan(FetchPlan.BASE).add("user", FetchPlan.BASE)))
                .one());
    }

    private Optional<WorkAction> openAction(UUID articleId) {
        return systemAuthenticator.withSystem(() -> dataManager.load(WorkAction.class)
                .query("select e from editlab_WorkAction e where e.subjectType = 'ARTICLE' "
                        + "and e.subjectId = :articleId and e.status = :status "
                        + "order by e.createdAt desc")
                .parameter("articleId", articleId)
                .parameter("status", WorkActionStatus.OPEN.getId())
                .fetchPlan(builder -> builder.addFetchPlan(FetchPlan.BASE).add("membership", FetchPlan.BASE))
                .maxResults(1)
                .optional());
    }
}
