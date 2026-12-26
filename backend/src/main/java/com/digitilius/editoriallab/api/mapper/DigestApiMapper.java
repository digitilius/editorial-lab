// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.mapper;

import com.digitilius.editoriallab.api.generated.model.Digest;
import com.digitilius.editoriallab.api.generated.model.DigestItem;
import com.digitilius.editoriallab.api.generated.model.DigestStatus;
import com.digitilius.editoriallab.api.generated.model.DigestSummary;
import com.digitilius.editoriallab.api.generated.model.TranslationMode;
import org.openapitools.jackson.nullable.JsonNullable;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

@Component("editlab_DigestApiMapper")
public class DigestApiMapper {

    private final ArticleApiMapper articleApiMapper;

    public DigestApiMapper(ArticleApiMapper articleApiMapper) {
        this.articleApiMapper = articleApiMapper;
    }

    public DigestSummary toSummary(com.digitilius.editoriallab.entity.Digest digest) {
        DigestSummary summary = new DigestSummary(digest.getId(), digest.getCreatedDate());
        summary.setOffice(articleApiMapper.toOfficeRef(digest.getOffice()));
        summary.setStatus(toApiStatus(digest.getStatus()));
        if (digest.getPeriodStart() != null) {
            summary.setPeriodStart(digest.getPeriodStart());
        }
        if (digest.getPeriodEnd() != null) {
            summary.setPeriodEnd(digest.getPeriodEnd());
        }
        return summary;
    }

    public Digest toDigest(com.digitilius.editoriallab.entity.Digest digest, List<com.digitilius.editoriallab.entity.DigestItem> items) {
        Digest model = new Digest();
        model.setId(digest.getId());
        model.setOffice(articleApiMapper.toOfficeRef(digest.getOffice()));
        model.setStatus(toApiStatus(digest.getStatus()));
        if (digest.getPeriodStart() != null) {
            model.setPeriodStart(digest.getPeriodStart());
        }
        if (digest.getPeriodEnd() != null) {
            model.setPeriodEnd(digest.getPeriodEnd());
        }
        List<DigestItem> apiItems = new ArrayList<>();
        items.stream()
                .sorted(Comparator.comparing(com.digitilius.editoriallab.entity.DigestItem::getCreatedDate)
                        .thenComparing(com.digitilius.editoriallab.entity.DigestItem::getId))
                .forEach(item -> apiItems.add(toItem(item)));
        model.setItems(apiItems);
        return model;
    }

    public DigestItem toItem(com.digitilius.editoriallab.entity.DigestItem item) {
        DigestItem model = new DigestItem(item.getId(), item.getTitle());
        if (item.getSummary() != null) {
            model.setSummary(item.getSummary());
        }
        if (item.getSourceUrl() != null && !item.getSourceUrl().isBlank()) {
            model.setSourceUrl(URI.create(item.getSourceUrl()));
        }
        if (item.getRecommendation() != null) {
            model.setRecommendation(item.getRecommendation());
        }
        model.setSelected(item.getSelected());
        if (item.getTranslationMode() != null) {
            model.setTranslationMode(toApiTranslationMode(item.getTranslationMode()));
        }
        if (item.getAssistantNote() != null) {
            model.setAssistantNote(item.getAssistantNote());
        }
        if (item.getCreatedArticle() != null) {
            model.setCreatedArticleId(JsonNullable.of(item.getCreatedArticle().getId()));
        } else {
            model.setCreatedArticleId(JsonNullable.of(null));
        }
        return model;
    }

    @Nullable
    public static DigestStatus toApiStatus(@Nullable com.digitilius.editoriallab.entity.DigestStatus status) {
        if (status == null || status.getId() == null) {
            return null;
        }
        return DigestStatus.fromValue(status.getId());
    }

    @Nullable
    public static com.digitilius.editoriallab.entity.TranslationMode toEntityTranslationMode(
            @Nullable TranslationMode mode) {
        if (mode == null) {
            return null;
        }
        return com.digitilius.editoriallab.entity.TranslationMode.fromId(mode.getValue());
    }

    @Nullable
    public static TranslationMode toApiTranslationMode(
            @Nullable com.digitilius.editoriallab.entity.TranslationMode mode) {
        if (mode == null || mode.getId() == null) {
            return null;
        }
        return TranslationMode.fromValue(mode.getId());
    }
}