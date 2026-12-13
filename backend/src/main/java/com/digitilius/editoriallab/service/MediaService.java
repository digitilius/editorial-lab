// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.document.DocumentErrorCode;
import com.digitilius.editoriallab.document.DocumentValidationException;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.Media;
import com.digitilius.editoriallab.files.ContentStorage;
import io.jmix.core.DataManager;
import io.jmix.core.FileRef;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayInputStream;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Article images: upload, listing and the check that a document references only images of its article.
 * <p>
 * Reads go through the secured {@link DataManager}, so office isolation and article visibility apply.
 */
@Service("editlab_MediaService")
public class MediaService {

    private final DataManager dataManager;
    private final ArticleService articleService;
    private final ContentStorage contentStorage;

    public MediaService(DataManager dataManager, ArticleService articleService, ContentStorage contentStorage) {
        this.dataManager = dataManager;
        this.articleService = articleService;
        this.contentStorage = contentStorage;
    }

    /**
     * Stores an image and binds it to the article and its office.
     *
     * @throws IllegalArgumentException when the content is not a png, jpeg, gif or webp image
     */
    @Transactional
    public Media upload(UUID articleId, byte[] content, @Nullable String alt) {
        Article article = articleService.get(articleId).orElseThrow(() -> new ArticleNotFoundException(articleId));
        ImageType type = ImageType.detect(content).orElseThrow(() -> new IllegalArgumentException(
                "Unsupported image format: only png, jpeg, gif and webp are accepted"));
        Media media = dataManager.create(Media.class);
        String key = ContentStorage.mediaKey(article.getOffice().getId(), articleId, media.getId(), type.extension());
        FileRef file = contentStorage.store(key, new ByteArrayInputStream(content));
        media.setArticle(article);
        media.setOffice(article.getOffice());
        media.setFile(file);
        media.setAlt(alt);
        try {
            return dataManager.save(media);
        } catch (RuntimeException exception) {
            contentStorage.delete(file);
            throw exception;
        }
    }

    @Transactional(readOnly = true)
    public List<Media> list(UUID articleId) {
        articleService.get(articleId).orElseThrow(() -> new ArticleNotFoundException(articleId));
        return dataManager.load(Media.class)
                .query("select m from editlab_Media m where m.article.id = :articleId order by m.createdDate, m.id")
                .parameter("articleId", articleId)
                .list();
    }

    @Transactional(readOnly = true)
    public Optional<Media> find(UUID mediaId) {
        return dataManager.load(Media.class).id(mediaId).optional();
    }

    /**
     * Rejects a document that references images of another article (or images that do not exist).
     */
    @Transactional(readOnly = true)
    public void requireOwnedBy(UUID articleId, Collection<UUID> mediaIds) {
        if (mediaIds.isEmpty()) {
            return;
        }
        Set<UUID> missing = new HashSet<>(mediaIds);
        missing.removeAll(dataManager.loadValue(
                        "select m.id from editlab_Media m where m.article.id = :articleId and m.id in :ids",
                        UUID.class)
                .parameter("articleId", articleId)
                .parameter("ids", List.copyOf(mediaIds))
                .list());
        if (!missing.isEmpty()) {
            throw new DocumentValidationException(DocumentErrorCode.VALIDATION,
                    "The document references images that do not belong to this article: " + missing);
        }
    }
}
