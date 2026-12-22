// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.service;

import com.digitilius.editoriallab.api.error.ApiException;
import com.digitilius.editoriallab.api.error.ErrorCode;
import com.digitilius.editoriallab.api.generated.model.JobAccepted;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticleSource;
import com.digitilius.editoriallab.entity.ArticleState;
import com.digitilius.editoriallab.security.NotOfficeMemberException;
import com.digitilius.editoriallab.service.ArticleNotFoundException;
import com.digitilius.editoriallab.service.ArticleService;
import com.digitilius.editoriallab.service.MembershipService;
import com.digitilius.editoriallab.service.chat.ChatGenerationRegistry;
import com.digitilius.editoriallab.service.writer.WriterDraftContextBuilder;
import com.digitilius.editoriallab.service.writer.WriterDraftInProgressException;
import com.digitilius.editoriallab.service.writer.WriterDraftRegistry;
import com.digitilius.editoriallab.service.writer.WriterDraftService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service("editlab_WriterDraftApiService")
public class WriterDraftApiService {

    private final ArticleService articleService;
    private final MembershipService membershipService;
    private final WriterDraftService writerDraftService;
    private final WriterDraftContextBuilder contextBuilder;
    private final ChatGenerationRegistry chatGenerationRegistry;
    private final WriterDraftRegistry writerDraftRegistry;

    public WriterDraftApiService(
            ArticleService articleService,
            MembershipService membershipService,
            WriterDraftService writerDraftService,
            WriterDraftContextBuilder contextBuilder,
            ChatGenerationRegistry chatGenerationRegistry,
            WriterDraftRegistry writerDraftRegistry) {
        this.articleService = articleService;
        this.membershipService = membershipService;
        this.writerDraftService = writerDraftService;
        this.contextBuilder = contextBuilder;
        this.chatGenerationRegistry = chatGenerationRegistry;
        this.writerDraftRegistry = writerDraftRegistry;
    }

    @Transactional
    public JobAccepted startDraft(UUID userId, UUID articleId) {
        Article article = articleService.get(articleId)
                .orElseThrow(() -> new ArticleNotFoundException(articleId));
        UUID membershipId = membershipService
                .findMembershipId(userId, article.getOffice().getId())
                .orElseThrow(NotOfficeMemberException::new);

        assertPreconditions(article);

        try {
            return writerDraftService.startDraft(userId, membershipId, article);
        } catch (WriterDraftInProgressException inProgress) {
            throw conflict("Writer draft already in progress");
        }
    }

    private void assertPreconditions(Article article) {
        if (article.getSource() != ArticleSource.WRITER) {
            throw conflict("Article is not a writer article");
        }
        if (article.getState() != ArticleState.ASSIGNMENT) {
            throw conflict("Article is not on the writer assignment step");
        }
        if (article.getCurrentVersion() != null) {
            throw conflict("Article already has a committed version");
        }
        if (writerDraftRegistry.get(article.getId()).isPresent()) {
            throw conflict("Writer draft already in progress");
        }
        if (chatGenerationRegistry.get(article.getId()).isPresent()) {
            throw conflict("Chat generation already in progress");
        }
        if (!contextBuilder.hasOutlineItems(article.getId())) {
            throw unprocessable("Outline has no items");
        }
        if (!contextBuilder.hasNonBlankSource(article.getId())) {
            throw unprocessable("Article has no source document with text");
        }
    }

    private static ApiException conflict(String detail) {
        return new ApiException(HttpStatus.CONFLICT, ErrorCode.CONFLICT, detail);
    }

    private static ApiException unprocessable(String detail) {
        return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, ErrorCode.VALIDATION, detail);
    }
}