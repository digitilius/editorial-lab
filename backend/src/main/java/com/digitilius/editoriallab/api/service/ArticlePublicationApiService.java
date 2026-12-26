// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.service;

import com.digitilius.editoriallab.api.error.ApiException;
import com.digitilius.editoriallab.api.error.ErrorCode;
import com.digitilius.editoriallab.api.generated.model.ArticlePublication;
import com.digitilius.editoriallab.api.generated.model.ReleaseGate;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.publication.ArticlePublicationService;
import com.digitilius.editoriallab.publication.ReleaseGateService;
import com.digitilius.editoriallab.service.ArticleNotFoundException;
import com.digitilius.editoriallab.service.ArticleService;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service("editlab_ArticlePublicationApiService")
public class ArticlePublicationApiService {

    private final ArticleService articleService;
    private final OfficeAccessService officeAccessService;
    private final ArticlePublicationService publicationService;
    private final ReleaseGateService releaseGateService;

    public ArticlePublicationApiService(
            ArticleService articleService,
            OfficeAccessService officeAccessService,
            ArticlePublicationService publicationService,
            ReleaseGateService releaseGateService) {
        this.articleService = articleService;
        this.officeAccessService = officeAccessService;
        this.publicationService = publicationService;
        this.releaseGateService = releaseGateService;
    }

    @Transactional(readOnly = true)
    public ArticlePublication getPublication(UUID userId, UUID articleId) {
        Article article = loadVisibleArticle(articleId);
        officeAccessService.requireActiveMembership(userId, article.getOffice().getId());
        return publicationService.getRepresentation(article);
    }

    @Transactional
    public ArticlePublication putPublication(UUID userId, UUID articleId, ArticlePublication body) {
        Article article = loadVisibleArticle(articleId);
        officeAccessService.requireEditor(userId, article.getOffice().getId());
        if (body.getArticleId() != null && !articleId.equals(body.getArticleId())) {
            throw validation("articleId must match path id");
        }
        body.setArticleId(articleId);
        return publicationService.upsert(article, body);
    }

    @Transactional(readOnly = true)
    public ReleaseGate getReleaseGate(UUID userId, UUID articleId) {
        Article article = loadVisibleArticle(articleId);
        officeAccessService.requireActiveMembership(userId, article.getOffice().getId());
        return releaseGateService.build(article);
    }

    private Article loadVisibleArticle(UUID articleId) {
        try {
            return articleService.get(articleId)
                    .orElseThrow(() -> new ArticleNotFoundException(articleId));
        } catch (ArticleNotFoundException exception) {
            throw new ApiException(HttpStatus.NOT_FOUND, ErrorCode.NOT_FOUND, "Article not found");
        }
    }

    private static ApiException validation(String detail) {
        return new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.VALIDATION, detail);
    }
}