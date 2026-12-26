// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.mapper;

import com.digitilius.editoriallab.entity.SourceDocument;
import com.digitilius.editoriallab.entity.SourceDocumentKind;
import com.digitilius.editoriallab.files.FileKind;
import com.digitilius.editoriallab.files.SignedUrlService;
import org.openapitools.jackson.nullable.JsonNullable;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;

import java.net.URI;

@Component("editlab_SourceApiMapper")
public class SourceApiMapper {

    private static final int TEXT_PREVIEW_MAX_CHARS = 200;

    private final ArticleApiMapper articleApiMapper;
    private final SignedUrlService signedUrlService;

    public SourceApiMapper(ArticleApiMapper articleApiMapper, SignedUrlService signedUrlService) {
        this.articleApiMapper = articleApiMapper;
        this.signedUrlService = signedUrlService;
    }

    public com.digitilius.editoriallab.api.generated.model.SourceDocument toSourceDocument(SourceDocument entity) {
        com.digitilius.editoriallab.api.generated.model.SourceDocumentKind apiKind = toApiKind(entity.getKind());
        com.digitilius.editoriallab.api.generated.model.SourceDocument model =
                new com.digitilius.editoriallab.api.generated.model.SourceDocument(
                        entity.getId(),
                        apiKind,
                        entity.getTitle(),
                        entity.getAddedAt());
        if (entity.getKind() == SourceDocumentKind.URL && entity.getUrl() != null) {
            model.setUrl(JsonNullable.of(URI.create(entity.getUrl())));
        } else {
            model.setUrl(null);
        }
        if (entity.getKind() == SourceDocumentKind.FILE && entity.getFile() != null) {
            model.setFileUrl(JsonNullable.of(signedUrlService.issue(FileKind.SOURCE, entity.getId()).url()));
        } else {
            model.setFileUrl(null);
        }
        String preview = textPreview(entity.getText());
        if (preview != null) {
            model.setTextPreview(preview);
        }
        if (entity.getText() != null) {
            model.setText(entity.getText());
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