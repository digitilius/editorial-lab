// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.controller;

import com.digitilius.editoriallab.api.generated.api.TextApi;
import com.digitilius.editoriallab.api.generated.model.CommitVersionRequest;
import com.digitilius.editoriallab.api.generated.model.Draft;
import com.digitilius.editoriallab.api.generated.model.DraftPut;
import com.digitilius.editoriallab.api.generated.model.Export;
import com.digitilius.editoriallab.api.generated.model.ExportVersionRequest;
import com.digitilius.editoriallab.api.generated.model.Media;
import com.digitilius.editoriallab.api.generated.model.TextVersion;
import com.digitilius.editoriallab.api.generated.model.TextVersionSummary;
import com.digitilius.editoriallab.api.generated.model.VersionDiff;
import com.digitilius.editoriallab.api.service.ArticlesApiService;
import com.digitilius.editoriallab.api.service.ExportApiService;
import com.digitilius.editoriallab.api.service.MediaApiService;
import com.digitilius.editoriallab.security.CurrentUserService;
import org.springframework.lang.Nullable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.UUID;

@RestController
public class TextController implements TextApi {

    private final CurrentUserService currentUserService;
    private final ArticlesApiService articlesApiService;
    private final MediaApiService mediaApiService;
    private final ExportApiService exportApiService;

    public TextController(CurrentUserService currentUserService,
                          ArticlesApiService articlesApiService,
                          MediaApiService mediaApiService,
                          ExportApiService exportApiService) {
        this.currentUserService = currentUserService;
        this.articlesApiService = articlesApiService;
        this.mediaApiService = mediaApiService;
        this.exportApiService = exportApiService;
    }

    @Override
    public Draft getDraft(UUID id) {
        UUID userId = currentUserService.requireUserId();
        return articlesApiService.getDraft(userId, id);
    }

    @Override
    public Draft putDraft(UUID id, DraftPut draftPut) {
        UUID userId = currentUserService.requireUserId();
        return articlesApiService.putDraft(userId, id, draftPut);
    }

    @Override
    public TextVersionSummary commitVersion(UUID id, CommitVersionRequest commitVersionRequest) {
        UUID userId = currentUserService.requireUserId();
        return articlesApiService.commitVersion(userId, id, commitVersionRequest);
    }

    @Override
    public List<TextVersionSummary> listVersions(UUID id) {
        UUID userId = currentUserService.requireUserId();
        return articlesApiService.listVersions(userId, id);
    }

    @Override
    public TextVersion getVersion(UUID id) {
        UUID userId = currentUserService.requireUserId();
        return articlesApiService.getVersion(userId, id);
    }

    @Override
    public VersionDiff diffVersions(UUID a, UUID b) {
        UUID userId = currentUserService.requireUserId();
        return articlesApiService.diffVersions(userId, a, b);
    }

    @Override
    public Media uploadMedia(MultipartFile file, UUID article, @Nullable String alt) {
        return mediaApiService.upload(file, article, alt);
    }

    @Override
    public List<Media> listArticleMedia(UUID id) {
        return mediaApiService.list(id);
    }

    @Override
    public Media getMedia(UUID id) {
        return mediaApiService.get(id);
    }

    @Override
    public Export exportVersion(UUID id, ExportVersionRequest exportVersionRequest) {
        return exportApiService.export(id, exportVersionRequest);
    }
}