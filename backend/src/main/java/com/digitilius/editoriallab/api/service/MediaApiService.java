// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.service;

import com.digitilius.editoriallab.api.error.ApiException;
import com.digitilius.editoriallab.api.error.ErrorCode;
import com.digitilius.editoriallab.api.generated.model.Media;
import com.digitilius.editoriallab.files.FileKind;
import com.digitilius.editoriallab.files.FilesProperties;
import com.digitilius.editoriallab.files.SignedUrlService;
import com.digitilius.editoriallab.service.MediaService;
import org.springframework.http.HttpStatus;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;
import java.util.UUID;

/**
 * Media operations of the text API: upload, listing and lookup. Every returned {@link Media} carries a
 * freshly signed URL.
 */
@Service("editlab_MediaApiService")
public class MediaApiService {

    static final int MAX_ALT_LENGTH = 1024;

    private final MediaService mediaService;
    private final SignedUrlService signedUrlService;
    private final FilesProperties filesProperties;

    public MediaApiService(MediaService mediaService,
                           SignedUrlService signedUrlService,
                           FilesProperties filesProperties) {
        this.mediaService = mediaService;
        this.signedUrlService = signedUrlService;
        this.filesProperties = filesProperties;
    }

    public Media upload(@Nullable MultipartFile file, @Nullable UUID articleId, @Nullable String alt) {
        if (file == null || file.isEmpty()) {
            throw validation("file is required");
        }
        if (articleId == null) {
            throw validation("article is required");
        }
        long maxSize = filesProperties.getMaxImageSize().toBytes();
        if (file.getSize() > maxSize) {
            throw validation("Image is larger than " + filesProperties.getMaxImageSize().toMegabytes() + " MB");
        }
        String normalizedAlt = alt == null || alt.isBlank() ? null : alt.strip();
        if (normalizedAlt != null && normalizedAlt.length() > MAX_ALT_LENGTH) {
            throw validation("alt must be at most " + MAX_ALT_LENGTH + " characters");
        }
        byte[] content;
        try {
            content = file.getBytes();
        } catch (IOException exception) {
            throw validation("file cannot be read");
        }
        return toApi(mediaService.upload(articleId, content, normalizedAlt));
    }

    public List<Media> list(UUID articleId) {
        return mediaService.list(articleId).stream().map(this::toApi).toList();
    }

    public Media get(UUID mediaId) {
        return mediaService.find(mediaId)
                .map(this::toApi)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, ErrorCode.NOT_FOUND, "Media not found"));
    }

    private Media toApi(com.digitilius.editoriallab.entity.Media media) {
        Media model = new Media(media.getId(), signedUrlService.issue(FileKind.MEDIA, media.getId()).url());
        model.setAlt(media.getAlt());
        return model;
    }

    private static ApiException validation(String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.VALIDATION, message);
    }
}
