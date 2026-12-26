// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.publication;

import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticlePublication;
import io.jmix.core.DataManager;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service("editlab_ArticlePublicationService")
public class ArticlePublicationService {

    private final DataManager dataManager;
    private final ArticlePublicationMapper mapper;

    public ArticlePublicationService(DataManager dataManager, ArticlePublicationMapper mapper) {
        this.dataManager = dataManager;
        this.mapper = mapper;
    }

    @Transactional(readOnly = true)
    public com.digitilius.editoriallab.api.generated.model.ArticlePublication getRepresentation(Article article) {
        Optional<ArticlePublication> stored = loadStored(article.getId());
        return mapper.toApi(article, stored.orElse(null));
    }

    @Transactional(readOnly = true)
    public Optional<ArticlePublication> loadStored(UUID articleId) {
        return dataManager.load(ArticlePublication.class)
                .query("select p from editlab_ArticlePublication p where p.article.id = :articleId")
                .parameter("articleId", articleId)
                .optional();
    }

    @Transactional
    public com.digitilius.editoriallab.api.generated.model.ArticlePublication upsert(
            Article article,
            com.digitilius.editoriallab.api.generated.model.ArticlePublication body) {
        ArticlePublication entity = loadStored(article.getId()).orElseGet(() -> {
            ArticlePublication created = dataManager.create(ArticlePublication.class);
            created.setOffice(article.getOffice());
            created.setArticle(article);
            created.setAiDisclosure(false);
            return created;
        });
        mapper.applyApi(entity, body);
        ArticlePublication saved = dataManager.save(entity);
        return mapper.toApi(article, saved);
    }
}