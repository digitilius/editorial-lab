// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import com.digitilius.editoriallab.api.error.ApiException;
import com.digitilius.editoriallab.api.error.ErrorCode;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.Digest;
import com.digitilius.editoriallab.entity.DigestItem;
import com.digitilius.editoriallab.entity.DigestStatus;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.WorkSubjectType;
import com.digitilius.editoriallab.service.MembershipService;
import com.digitilius.editoriallab.service.TranslationArticleService;
import io.jmix.core.DataManager;
import io.jmix.core.FetchPlan;
import io.jmix.core.security.SystemAuthenticator;
import jakarta.persistence.LockModeType;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Digest panel actions (complete-selection). Foreign-office access uses 403 NO_MEMBERSHIP, same as
 * {@link ArticleActionService#perform} which throws {@link com.digitilius.editoriallab.security.NotOfficeMemberException}
 * mapped to 403 before article visibility checks on non-members.
 */
@Service
public class DigestActionService {

    public static final String COMPLETE_SELECTION = "complete-selection";

    public record CompletionResult(Digest digest) {
    }

    private final DataManager dataManager;
    private final MembershipService membershipService;
    private final EngineClient engineClient;
    private final EngineProperties engineProperties;
    private final TaskProjection taskProjection;
    private final TranslationArticleService translationArticleService;
    private final TranslationProcessStarter translationProcessStarter;
    private final SystemAuthenticator systemAuthenticator;

    public DigestActionService(DataManager dataManager,
                               MembershipService membershipService,
                               EngineClient engineClient,
                               EngineProperties engineProperties,
                               TaskProjection taskProjection,
                               TranslationArticleService translationArticleService,
                               TranslationProcessStarter translationProcessStarter,
                               SystemAuthenticator systemAuthenticator) {
        this.dataManager = dataManager;
        this.membershipService = membershipService;
        this.engineClient = engineClient;
        this.engineProperties = engineProperties;
        this.taskProjection = taskProjection;
        this.translationArticleService = translationArticleService;
        this.translationProcessStarter = translationProcessStarter;
        this.systemAuthenticator = systemAuthenticator;
    }

    @Transactional
    public CompletionResult completeSelection(UUID digestId, UUID userId) {
        if (!engineProperties.isEnabled()) {
            throw engineUnavailable();
        }
        Digest digest = systemAuthenticator.withSystem(() -> dataManager.load(Digest.class)
                .id(digestId)
                .lockMode(LockModeType.PESSIMISTIC_WRITE)
                .fetchPlan(builder -> builder.addFetchPlan(FetchPlan.BASE).add("office", FetchPlan.BASE))
                .optional()
                .orElse(null));
        if (digest == null) {
            throw notFound();
        }
        UUID officeId = digest.getOffice().getId();
        try {
            membershipService.requireRole(userId, officeId, MembershipRole.EDITOR);
        } catch (org.springframework.security.access.AccessDeniedException denied) {
            if (!membershipService.isActiveMember(userId, officeId)) {
                throw noMembership();
            }
            throw roleRequired();
        }

        DigestStatus status = digest.getStatus();
        if (status == DigestStatus.COMPLETED) {
            throw conflict("Digest selection is already completed");
        }
        if (status == DigestStatus.COLLECTING) {
            throw conflict("Digest is still collecting items");
        }
        if (digest.getProcessInstanceId() == null) {
            throw conflict("Digest has no active selection task");
        }

        String processInstanceId = digest.getProcessInstanceId();
        EngineTask selectTask = findOpenSelectTask(processInstanceId);
        if (selectTask == null) {
            throw conflict("Digest selection task is not available");
        }

        Membership editor = membershipService.findActiveMembership(userId, officeId)
                .orElseThrow(() -> noMembership());
        String editorMembershipId = editor.getId().toString();
        claimIfFree(selectTask, editorMembershipId);

        List<DigestItem> items = dataManager.load(DigestItem.class)
                .query("select i from editlab_DigestItem i where i.digest.id = :digestId")
                .parameter("digestId", digestId)
                .fetchPlan(builder -> builder.addFetchPlan(FetchPlan.BASE).add("createdArticle", FetchPlan.INSTANCE_NAME))
                .list();
        List<DigestItem> selected = items.stream().filter(DigestItem::getSelected).toList();

        if (!selected.isEmpty() && !hasActiveTranslationProcess(officeId)) {
            throw unprocessable("Office has no active translationCycle process");
        }
        for (DigestItem item : selected) {
            if (item.getSourceUrl() == null || item.getSourceUrl().isBlank()) {
                throw unprocessable("Selected item " + item.getId() + " has no source URL");
            }
        }

        String hasCandidates = selected.isEmpty() ? "false" : "true";
        try {
            for (DigestItem item : selected) {
                Article article = translationArticleService.createFromDigestItemIfAbsent(item);
                translationProcessStarter.startSynchronously(article.getId());
            }
            engine(() -> {
                engineClient.complete(selectTask.id(), Map.of(DigestCycleProcess.VAR_HAS_CANDIDATES, hasCandidates));
                return null;
            });
        } catch (ProcessActionException e) {
            throw conflict(e.getMessage());
        } catch (EngineException e) {
            throw engineUnavailable();
        } catch (RuntimeException e) {
            if (e instanceof ApiException api) {
                throw api;
            }
            throw engineUnavailable();
        }

        digest.setStatus(DigestStatus.COMPLETED);
        Digest savedDigest = systemAuthenticator.withSystem(() -> dataManager.save(digest));

        // The digest row stays locked (PESSIMISTIC_WRITE) until this transaction commits, and the
        // reconciliation reads that row in a REQUIRES_NEW transaction. Running it here would wait on
        // our own lock forever (HSQLDB has no lock timeout), so reconcile only after the commit.
        reconcileAfterCommit(processInstanceId);

        return new CompletionResult(savedDigest);
    }

    private void reconcileAfterCommit(String processInstanceId) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    reconcile(processInstanceId);
                }
            });
        } else {
            reconcile(processInstanceId);
        }
    }

    private void reconcile(String processInstanceId) {
        try {
            systemAuthenticator.withSystem(() -> taskProjection.reconcileProcessInstance(processInstanceId));
        } catch (EngineException e) {
            throw engineUnavailable();
        }
    }

    private boolean hasActiveTranslationProcess(UUID officeId) {
        return systemAuthenticator.withSystem(() -> {
            Long count = dataManager.loadValue(
                            "select count(op) from editlab_OfficeProcess op where op.office.id = :officeId "
                                    + "and op.processKey = :key and op.subjectType = :subject and op.active = true",
                            Long.class)
                    .parameter("officeId", officeId)
                    .parameter("key", TranslationCycleProcess.PROCESS_KEY)
                    .parameter("subject", WorkSubjectType.ARTICLE.getId())
                    .one();
            return count != null && count > 0;
        });
    }

    private EngineTask findOpenSelectTask(String processInstanceId) {
        List<EngineTask> tasks = engine(() -> engineClient.tasksOfProcessInstance(processInstanceId));
        return tasks.stream()
                .filter(t -> DigestCycleProcess.TASK_SELECT.equals(t.taskDefinitionKey()))
                .findFirst()
                .orElse(null);
    }

    private void claimIfFree(EngineTask task, String callerId) {
        if (task.assignee() == null) {
            try {
                engine(() -> {
                    engineClient.claim(task.id(), callerId);
                    return null;
                });
            } catch (EngineConflictException e) {
                throw conflict("Another editor has already taken this selection task");
            }
        } else if (!task.assignee().equals(callerId)) {
            throw conflict("Another editor has already taken this selection task");
        }
    }

    private static <T> T engine(java.util.function.Supplier<T> call) {
        try {
            return call.get();
        } catch (EngineConflictException | EngineNotFoundException e) {
            throw new ProcessActionException(ProcessActionException.Reason.NOT_AVAILABLE, e.getMessage());
        } catch (EngineException e) {
            throw e;
        }
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, ErrorCode.NOT_FOUND, "Digest not found");
    }

    private static ApiException noMembership() {
        return new ApiException(HttpStatus.FORBIDDEN, ErrorCode.NO_MEMBERSHIP,
                "No active membership in this office");
    }

    private static ApiException roleRequired() {
        return new ApiException(HttpStatus.FORBIDDEN, ErrorCode.ROLE_REQUIRED,
                "Editor role is required for this action");
    }

    private static ApiException conflict(String detail) {
        return new ApiException(HttpStatus.CONFLICT, ErrorCode.CONFLICT, detail);
    }

    private static ApiException unprocessable(String detail) {
        return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, ErrorCode.VALIDATION, detail);
    }

    private static ApiException engineUnavailable() {
        return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, ErrorCode.ENGINE_UNAVAILABLE,
                "The process engine is unavailable, try again later");
    }
}