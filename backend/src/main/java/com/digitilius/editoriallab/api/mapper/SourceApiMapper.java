// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.mapper;

import com.digitilius.editoriallab.entity.SourceDocument;
import com.digitilius.editoriallab.entity.SourceDocumentKind;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;

@Component("editlab_SourceApiMapper")
public class SourceApiMapper {

    private static final int TEXT_PREVIEW_MAX_CHARS = 200;

    private final ArticleApiMapper articleApiMapper;

    public SourceApiMapper(ArticleApiMapper articleApiMapper) {
        this.articleApiMapper = articleApiMapper;
    }

    public com.digitilius.editoriallab.api.generated.model.SourceDocument toSourceDocument(SourceDocument entity) {
        com.digitilius.editoriallab.api.generated.model.SourceDocumentKind apiKind = toApiKind(entity.getKind());
        com.digitilius.editoriallab.api.generated.model.SourceDocument model =
                new com.digitilius.editoriallab.api.generated.model.SourceDocument(
                        entity.getId(),
                        apiKind,
                        entity.getTitle(),
                        entity.getAddedAt());
        model.setUrl(null);
        model.setFileUrl(null);
        String preview = textPreview(entity.getText());
        if (preview != null) {
            model.setTextPreview(preview);
        }
        model.setAddedBy(articleApiMapper.toMemberRef(entity.getAddedBy()));
        return model;
    }

    @Nullable
    private static com.digitilius.editoriallab.api.generated.model.SourceDocumentKind toApiKind(
            @Nullable SourceDocumentKind kind) {
        if (kind == null) {
            return null;
        }
        return com.digitilius.editoriallab.api.generated.model.SourceDocumentKind.fromValue(kind.getId());
    }

    @Nullable
    static String textPreview(@Nullable String text) {
        if (text == null) {
            return null;
        }
        int length = text.length();
        if (length <= TEXT_PREVIEW_MAX_CHARS) {
            return text;
        }
        int end = TEXT_PREVIEW_MAX_CHARS;
        if (Character.isHighSurrogate(text.charAt(end - 1))) {
            end--;
        }
        return text.substring(0, end);
    }
}