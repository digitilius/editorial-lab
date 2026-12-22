// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.service;

import com.digitilius.editoriallab.api.error.ApiException;
import com.digitilius.editoriallab.api.error.ErrorCode;
import com.digitilius.editoriallab.api.generated.model.Outline;
import com.digitilius.editoriallab.api.mapper.OutlineApiMapper;
import com.digitilius.editoriallab.service.ArticleNotFoundException;
import com.digitilius.editoriallab.service.ArticleService;
import com.digitilius.editoriallab.service.OutlineService;
import com.digitilius.editoriallab.service.OutlineState;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service("editlab_OutlineApiService")
public class OutlineApiService {

    private final ArticleService articleService;
    private final OutlineService outlineService;
    private final OutlineApiMapper outlineApiMapper;

    public OutlineApiService(
            ArticleService articleService,
            OutlineService outlineService,
            OutlineApiMapper outlineApiMapper) {
        this.articleService = articleService;
        this.outlineService = outlineService;
        this.outlineApiMapper = outlineApiMapper;
    }

    @Transactional(readOnly = true)
    public Outline getOutline(UUID userId, UUID articleId) {
        ensureArticleVisible(articleId);
        OutlineState state = outlineService.get(articleId)
                .orElseThrow(() -> new ArticleNotFoundException(articleId));
        return outlineApiMapper.toApi(state);
    }

    @Transactional
    public Outline putOutline(UUID userId, UUID articleId, Outline outline) {
        if (outline == null) {
            throw validation("Request body is required");
        }
        if (outline.getRevision() == null) {
            throw validation("revision is required");
        }
        if (outline.getItems() == null) {
            throw validation("items is required");
        }
        ensureArticleVisible(articleId);
        OutlineState saved = outlineService.saveFromApi(articleId, outline.getRevision(), outline);
        return outlineApiMapper.toApi(saved);
    }

    private void ensureArticleVisible(UUID articleId) {
        articleService.get(articleId).orElseThrow(() -> new ArticleNotFoundException(articleId));
    }

    private static ApiException validation(String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.VALIDATION, message);
    }
}