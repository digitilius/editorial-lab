// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.publication;

import com.digitilius.editoriallab.api.generated.model.ArticlePublication;
import com.digitilius.editoriallab.api.generated.model.ReleaseGatePreview;
import com.digitilius.editoriallab.api.generated.model.TranslationMode;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.TextVersion;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import org.openapitools.jackson.nullable.JsonNullable;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

@Component("editlab_ReleaseGatePreviewBuilder")
public class ReleaseGatePreviewBuilder {

    private final ObjectMapper objectMapper;
    private final PublicationAttributionSupport attributionSupport;

    public ReleaseGatePreviewBuilder(ObjectMapper objectMapper, PublicationAttributionSupport attributionSupport) {
        this.objectMapper = objectMapper;
        this.attributionSupport = attributionSupport;
    }

    public ReleaseGatePreview build(
            Article article,
            ArticlePublication publication,
            @Nullable TextVersion version,
            @Nullable Membership proofreadEditor) {
        ReleaseGatePreview preview = new ReleaseGatePreview();
        preview.setTitle(article.getTitle());
        preview.setByline(attributionSupport.buildBylineText(
                article, toEntityPublication(publication), proofreadEditor));
        preview.setEditorNote(ArticlePublicationMapper.isBlank(publication.getEditorNote())
                ? JsonNullable.of(null)
                : JsonNullable.of(publication.getEditorNote()));
        preview.setTags(publication.getTags() == null ? List.of() : publication.getTags());
        preview.setOriginalLabel(JsonNullable.of(attributionSupport.originalLabel(article)));
        preview.setTranslationMode(JsonNullable.of(toApiTranslationMode(article.getTranslationMode())));
        preview.setAiDisclosureText(Boolean.TRUE.equals(publication.getAiDisclosure())
                ? JsonNullable.of(PublicationAttributionSupport.AI_DISCLOSURE_TEXT)
                : JsonNullable.of(null));
        if (version == null || version.getDocument() == null || version.getDocument().isBlank()) {
            preview.setBody(JsonNullable.of(null));
        } else {
            preview.setBody(JsonNullable.of(parseDocumentMap(version.getDocument())));
        }
        return preview;
    }

    @Nullable
    private TranslationMode toApiTranslationMode(
            @Nullable com.digitilius.editoriallab.entity.TranslationMode mode) {
        if (mode == null) {
            return null;
        }
        return switch (mode) {
            case FULL -> TranslationMode.FULL;
            case SUMMARY -> TranslationMode.SUMMARY;
        };
    }

    private static com.digitilius.editoriallab.entity.ArticlePublication toEntityPublication(
            ArticlePublication api) {
        com.digitilius.editoriallab.entity.ArticlePublication entity =
                new com.digitilius.editoriallab.entity.ArticlePublication();
        entity.setEditorNote(api.getEditorNote());
        entity.setAiDisclosure(Boolean.TRUE.equals(api.getAiDisclosure()));
        if (api.getOriginalPublishedAt() != null && api.getOriginalPublishedAt().isPresent()) {
            entity.setOriginalPublishedAt(api.getOriginalPublishedAt().get());
        }
        return entity;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> parseDocumentMap(String json) {
        try {
            return objectMapper.readValue(json, Map.class);
        } catch (JacksonException exception) {
            throw new IllegalStateException("Stored document is invalid JSON", exception);
        }
    }
}