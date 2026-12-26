// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.publication;

import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticlePublication;
import com.digitilius.editoriallab.entity.DigestItem;
import java.net.URI;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.openapitools.jackson.nullable.JsonNullable;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;

@Component("editlab_ArticlePublicationMapper")
public class ArticlePublicationMapper {

    private final ArticlePublicationJson json;

    public ArticlePublicationMapper(ArticlePublicationJson json) {
        this.json = json;
    }

    public com.digitilius.editoriallab.api.generated.model.ArticlePublication toApi(
            Article article,
            @Nullable ArticlePublication entity) {
        com.digitilius.editoriallab.api.generated.model.ArticlePublication model =
                new com.digitilius.editoriallab.api.generated.model.ArticlePublication();
        model.setArticleId(article.getId());
        if (entity != null) {
            model.setTargetId(entity.getTargetId() == null
                    ? JsonNullable.of(null)
                    : JsonNullable.of(entity.getTargetId()));
            model.setCategories(json.readStringList(entity.getCategoriesJson()));
            model.setTags(json.readStringList(entity.getTagsJson()));
            if (entity.getAttribution() != null) {
                model.setAttribution(entity.getAttribution());
            }
            model.setOriginalPublishedAt(JsonNullable.of(entity.getOriginalPublishedAt()));
            if (entity.getEditorNote() != null) {
                model.setEditorNote(entity.getEditorNote());
            }
            model.setAiDisclosure(Boolean.TRUE.equals(entity.getAiDisclosure()));
            if (entity.getExternalUrl() != null) {
                model.setExternalUrl(JsonNullable.of(URI.create(entity.getExternalUrl())));
            } else {
                model.setExternalUrl(JsonNullable.of(null));
            }
        } else {
            model.setTargetId(JsonNullable.of(null));
            model.setCategories(List.of());
            model.setTags(List.of());
            model.setAttribution("");
            model.setOriginalPublishedAt(JsonNullable.of(fallbackOriginalDate(article)));
            model.setEditorNote("");
            model.setAiDisclosure(false);
            model.setExternalUrl(JsonNullable.of(null));
        }
        return model;
    }

    public void applyApi(
            ArticlePublication entity,
            com.digitilius.editoriallab.api.generated.model.ArticlePublication body) {
        if (body.getTargetId() != null && body.getTargetId().isPresent()) {
            entity.setTargetId(body.getTargetId().get());
        }
        entity.setCategoriesJson(json.writeStringList(ArticlePublicationJson.emptyIfNull(body.getCategories())));
        entity.setTagsJson(json.writeStringList(ArticlePublicationJson.emptyIfNull(body.getTags())));
        entity.setAttribution(body.getAttribution() == null ? "" : body.getAttribution());
        entity.setOriginalPublishedAt(unwrapOffsetDateTime(body.getOriginalPublishedAt()));
        entity.setEditorNote(body.getEditorNote() == null ? "" : body.getEditorNote());
        if (body.getAiDisclosure() != null) {
            entity.setAiDisclosure(body.getAiDisclosure());
        } else if (entity.getAiDisclosure() == null) {
            entity.setAiDisclosure(false);
        }
        if (body.getExternalUrl() != null && body.getExternalUrl().isPresent()) {
            URI uri = body.getExternalUrl().get();
            entity.setExternalUrl(uri == null ? null : uri.toString());
        }
    }

    @Nullable
    public static OffsetDateTime effectiveOriginalPublishedAt(
            Article article,
            com.digitilius.editoriallab.api.generated.model.ArticlePublication publication) {
        OffsetDateTime fromPublication = unwrapOffsetDateTime(publication.getOriginalPublishedAt());
        if (fromPublication != null) {
            return fromPublication;
        }
        return fallbackOriginalDate(article);
    }

    @Nullable
    private static OffsetDateTime unwrapOffsetDateTime(@Nullable JsonNullable<OffsetDateTime> value) {
        if (value == null || !value.isPresent()) {
            return null;
        }
        return value.get();
    }

    @Nullable
    private static OffsetDateTime fallbackOriginalDate(Article article) {
        DigestItem item = article.getDigestItem();
        if (item != null && item.getPublishedAt() != null) {
            return item.getPublishedAt();
        }
        return null;
    }

    public static boolean isBlank(@Nullable String value) {
        return value == null || value.isBlank();
    }
}