// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.controller;

import com.digitilius.editoriallab.api.generated.api.ArticlesApi;
import com.digitilius.editoriallab.api.generated.model.Article;
import com.digitilius.editoriallab.api.generated.model.ArticleCreate;
import com.digitilius.editoriallab.api.generated.model.ArticlePage;
import com.digitilius.editoriallab.api.generated.model.ArticlePatch;
import com.digitilius.editoriallab.api.generated.model.ArticleState;
import com.digitilius.editoriallab.api.generated.model.ModelImport;
import com.digitilius.editoriallab.api.generated.model.WorkAction;
import com.digitilius.editoriallab.api.generated.model.WorkSubjectType;
import com.digitilius.editoriallab.api.service.ActionsApiService;
import com.digitilius.editoriallab.api.generated.model.ArticlePublication;
import com.digitilius.editoriallab.api.generated.model.ReleaseGate;
import com.digitilius.editoriallab.api.service.ArticlePublicationApiService;
import com.digitilius.editoriallab.api.service.ArticlesApiService;
import com.digitilius.editoriallab.api.service.ImportApiService;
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
    private final ImportApiService importApiService;
    private final ActionsApiService actionsApiService;
    private final ArticlePublicationApiService articlePublicationApiService;

    public ArticlesController(CurrentUserService currentUserService,
                              ArticlesApiService articlesApiService,
                              ImportApiService importApiService,
                              ActionsApiService actionsApiService,
                              ArticlePublicationApiService articlePublicationApiService) {
        this.importApiService = importApiService;
        this.actionsApiService = actionsApiService;
        this.currentUserService = currentUserService;
        this.articlesApiService = articlesApiService;
        this.articlePublicationApiService = articlePublicationApiService;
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
    public ArticlePublication getArticlePublication(UUID id) {
        UUID userId = currentUserService.requireUserId();
        return articlePublicationApiService.getPublication(userId, id);
    }

    @Override
    public ArticlePublication putArticlePublication(UUID id, ArticlePublication articlePublication) {
        UUID userId = currentUserService.requireUserId();
        return articlePublicationApiService.putPublication(userId, id, articlePublication);
    }

    @Override
    public ReleaseGate getReleaseGate(UUID id) {
        UUID userId = currentUserService.requireUserId();
        return articlePublicationApiService.getReleaseGate(userId, id);
    }

    @Override
    public ModelImport createImport(MultipartFile file, UUID office) {
        return importApiService.create(file, office);
    }

    @Override
    public ModelImport getImport(UUID id) {
        return importApiService.get(id);
    }

    @Override
    public List<WorkAction> listActions(@Nullable UUID office,
                                        @Nullable ArticleState state,
                                        @Nullable LocalDate deadlineBefore,
                                        @Nullable WorkSubjectType subjectType) {
        return actionsApiService.list(
                currentUserService.requireUserId(), office, subjectType, state, deadlineBefore);
    }
}