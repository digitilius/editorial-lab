// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.publication;

import com.digitilius.editoriallab.api.generated.model.ArticlePublication;
import com.digitilius.editoriallab.api.generated.model.MemberRef;
import com.digitilius.editoriallab.api.generated.model.ReleaseGatePreview;
import com.digitilius.editoriallab.api.generated.model.TranslationMode;
import com.digitilius.editoriallab.api.mapper.ArticleApiMapper;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.DigestItem;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.OfficeFeedSource;
import com.digitilius.editoriallab.entity.TextVersion;
import java.net.URI;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import org.openapitools.jackson.nullable.JsonNullable;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

@Component("editlab_ReleaseGatePreviewBuilder")
public class ReleaseGatePreviewBuilder {

    private static final String AI_DISCLOSURE_TEXT =
            "Перевод подготовлен с использованием ИИ-ассистента и отредактирован человеком.";

    private final ArticleApiMapper articleApiMapper;
    private final ObjectMapper objectMapper;

    public ReleaseGatePreviewBuilder(ArticleApiMapper articleApiMapper, ObjectMapper objectMapper) {
        this.articleApiMapper = articleApiMapper;
        this.objectMapper = objectMapper;
    }

    public ReleaseGatePreview build(
            Article article,
            ArticlePublication publication,
            @Nullable TextVersion version,
            @Nullable Membership proofreadEditor) {
        ReleaseGatePreview preview = new ReleaseGatePreview();
        preview.setTitle(article.getTitle());
        preview.setByline(buildByline(article, publication, proofreadEditor));
        preview.setEditorNote(ArticlePublicationMapper.isBlank(publication.getEditorNote())
                ? JsonNullable.of(null)
                : JsonNullable.of(publication.getEditorNote()));
        preview.setTags(publication.getTags() == null ? List.of() : publication.getTags());
        preview.setOriginalLabel(JsonNullable.of(originalLabel(article)));
        preview.setTranslationMode(JsonNullable.of(toApiTranslationMode(article.getTranslationMode())));
        preview.setAiDisclosureText(Boolean.TRUE.equals(publication.getAiDisclosure())
                ? JsonNullable.of(AI_DISCLOSURE_TEXT)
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

    @Nullable
    private String originalLabel(Article article) {
        DigestItem item = article.getDigestItem();
        if (item == null) {
            return "Оригинал";
        }
        OfficeFeedSource feed = item.getFeedSource();
        if (feed != null && feed.getTitle() != null && !feed.getTitle().isBlank()) {
            return feed.getTitle().trim();
        }
        String url = item.getSourceUrl();
        if (url != null && !url.isBlank()) {
            try {
                URI uri = URI.create(url.trim());
                if (uri.getHost() != null) {
                    return uri.getHost();
                }
            } catch (IllegalArgumentException ignored) {
                return url;
            }
        }
        if (item.getTitle() != null && !item.getTitle().isBlank()) {
            return item.getTitle().trim();
        }
        return "Оригинал";
    }

    private String buildByline(
            Article article,
            ArticlePublication publication,
            @Nullable Membership proofreadEditor) {
        StringBuilder line = new StringBuilder();
        appendPart(line, "Оригинал", originalSourceLabel(article));
        appendPart(line, "Автор", memberDisplayName(article.getAuthor()));
        OffsetDateTime originalDate =
                ArticlePublicationMapper.effectiveOriginalPublishedAt(article, publication);
        if (originalDate != null) {
            appendRaw(line, originalDate.format(DateTimeFormatter.ofPattern("dd.MM.yyyy")));
        }
        if (article.getOffice() != null) {
            appendPart(line, "Перевод", article.getOffice().getName());
        }
        appendPart(line, "Автор", memberDisplayName(article.getAuthor()));
        if (proofreadEditor != null) {
            appendPart(line, "Перевод и редактура", memberDisplayName(proofreadEditor));
        }
        String result = line.toString().trim();
        if (result.isEmpty()) {
            return "";
        }
        return result.endsWith(".") ? result : result + ".";
    }

    @Nullable
    private String memberDisplayName(@Nullable Membership membership) {
        MemberRef ref = articleApiMapper.toMemberRef(membership);
        return ref == null ? null : ref.getFullName();
    }

    @Nullable
    private static String originalSourceLabel(Article article) {
        DigestItem item = article.getDigestItem();
        if (item == null) {
            return null;
        }
        if (item.getSourceUrl() != null && !item.getSourceUrl().isBlank()) {
            return item.getSourceUrl().trim();
        }
        return item.getTitle();
    }

    private static void appendPart(StringBuilder line, String label, @Nullable String value) {
        if (value == null || value.isBlank()) {
            return;
        }
        if (!line.isEmpty()) {
            line.append(' ');
        }
        line.append(label).append(": ").append(value.trim()).append('.');
    }

    private static void appendRaw(StringBuilder line, String value) {
        if (value == null || value.isBlank()) {
            return;
        }
        if (!line.isEmpty()) {
            line.append(' ');
        }
        line.append(value.trim()).append('.');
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