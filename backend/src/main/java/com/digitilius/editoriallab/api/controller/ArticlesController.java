// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.controller;

import com.digitilius.editoriallab.api.error.OperationNotImplementedException;
import com.digitilius.editoriallab.api.generated.api.ArticlesApi;
import com.digitilius.editoriallab.api.generated.model.Article;
import com.digitilius.editoriallab.api.generated.model.ArticleCreate;
import com.digitilius.editoriallab.api.generated.model.ArticlePage;
import com.digitilius.editoriallab.api.generated.model.ArticlePatch;
import com.digitilius.editoriallab.api.generated.model.ArticleState;
import com.digitilius.editoriallab.api.generated.model.ModelImport;
import com.digitilius.editoriallab.api.generated.model.WorkAction;
import com.digitilius.editoriallab.api.service.ArticlesApiService;
import com.digitilius.editoriallab.security.CurrentUserService;
import org.springframework.lang.Nullable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@RestController
public class ArticlesController implements ArticlesApi {

    private final CurrentUserService currentUserService;
    private final ArticlesApiService articlesApiService;

    public ArticlesController(CurrentUserService currentUserService,
                              ArticlesApiService articlesApiService) {
        this.currentUserService = currentUserService;
        this.articlesApiService = articlesApiService;
    }

    @Override
    public ArticlePage listArticles(@Nullable UUID office,
                                    @Nullable ArticleState state,
                                    @Nullable String q,
                                    Integer page,
                                    Integer size) {
        UUID userId = currentUserService.requireUserId();
        return articlesApiService.listArticles(userId, office, state, q, page, size);
    }

    @Override
    public Article createArticle(ArticleCreate articleCreate) {
        UUID userId = currentUserService.requireUserId();
        return articlesApiService.createArticle(userId, articleCreate);
    }

    @Override
    public Article getArticle(UUID id) {
        UUID userId = currentUserService.requireUserId();
        return articlesApiService.getArticle(userId, id);
    }

    @Override
    public Article patchArticle(UUID id, ArticlePatch articlePatch) {
        UUID userId = currentUserService.requireUserId();
        return articlesApiService.patchArticle(userId, id, articlePatch);
    }

    @Override
    public ModelImport createImport(MultipartFile file, UUID office) {
        throw new OperationNotImplementedException("createImport");
    }

    @Override
    public ModelImport getImport(UUID id) {
        throw new OperationNotImplementedException("getImport");
    }

    @Override
    public List<WorkAction> listActions(@Nullable UUID office,
                                        @Nullable ArticleState state,
                                        @Nullable LocalDate deadlineBefore) {
        throw new OperationNotImplementedException("listActions");
    }
}