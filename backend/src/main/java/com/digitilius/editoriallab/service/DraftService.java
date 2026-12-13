// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.security.CurrentUserService;
import com.digitilius.editoriallab.document.DocumentProcessor;
import com.digitilius.editoriallab.document.MediaReferences;
import com.digitilius.editoriallab.document.NormalizedDocument;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.Membership;
import io.jmix.core.DataManager;
import jakarta.persistence.LockModeType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Service("editlab_DraftService")
public class DraftService {

    private final DataManager dataManager;
    private final CurrentUserService currentUserService;
    private final DocumentProcessor documentProcessor;
    private final MediaService mediaService;

    public DraftService(DataManager dataManager,
                        CurrentUserService currentUserService,
                        DocumentProcessor documentProcessor,
                        MediaService mediaService) {
        this.dataManager = dataManager;
        this.currentUserService = currentUserService;
        this.documentProcessor = documentProcessor;
        this.mediaService = mediaService;
    }

    @Transactional(readOnly = true)
    public Optional<DraftState> get(UUID articleId) {
        return dataManager.load(Article.class).id(articleId).optional()
                .map(article -> new DraftState(
                        article.getWorkingDraft(),
                        article.getDraftRevision() == null ? 0 : article.getDraftRevision(),
                        Boolean.TRUE.equals(article.getWorkingDraftDirty()),
                        article.getLastModifiedDate()));
    }

    @Transactional
    public DraftState save(UUID articleId, int expectedRevision, String documentJson) {
        UUID userId = currentUserService.requireUserId();

        Article article = dataManager.load(Article.class)
                .id(articleId)
                .lockMode(LockModeType.PESSIMISTIC_WRITE)
                .optional()
                .orElseThrow(() -> new ArticleNotFoundException(articleId));

        Membership assignee = article.getCurrentAssignee();
        if (assignee == null || assignee.getUser() == null
                || !Objects.equals(userId, assignee.getUser().getId())) {
            throw new DraftConflictException(DraftConflictException.Reason.NOT_ASSIGNEE);
        }

        int storedRevision = article.getDraftRevision() == null ? 0 : article.getDraftRevision();
        if (storedRevision != expectedRevision) {
            throw new DraftConflictException(DraftConflictException.Reason.STALE_REVISION);
        }

        NormalizedDocument normalized = documentProcessor.normalize(documentJson);
        mediaService.requireOwnedBy(articleId, MediaReferences.collect(normalized.document()));
        article.setWorkingDraft(normalized.json());
        article.setDraftRevision(storedRevision + 1);
        article.setWorkingDraftDirty(true);
        Article saved = dataManager.save(article);

        return new DraftState(
                saved.getWorkingDraft(),
                saved.getDraftRevision(),
                Boolean.TRUE.equals(saved.getWorkingDraftDirty()),
                saved.getLastModifiedDate());
    }
}