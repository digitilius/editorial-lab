// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.controller;

import com.digitilius.editoriallab.api.generated.api.DigestsApi;
import com.digitilius.editoriallab.api.generated.model.ActionRequest;
import com.digitilius.editoriallab.api.generated.model.Digest;
import com.digitilius.editoriallab.api.generated.model.DigestActionPanel;
import com.digitilius.editoriallab.api.generated.model.DigestItemsPatch;
import com.digitilius.editoriallab.api.generated.model.DigestPanelAction;
import com.digitilius.editoriallab.api.generated.model.DigestSummary;
import com.digitilius.editoriallab.api.generated.model.StartDigestRequest;
import com.digitilius.editoriallab.api.service.DigestsApiService;
import com.digitilius.editoriallab.security.CurrentUserService;
import org.springframework.lang.Nullable;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
public class DigestsController implements DigestsApi {

    private final CurrentUserService currentUserService;
    private final DigestsApiService digestsApiService;

    public DigestsController(CurrentUserService currentUserService, DigestsApiService digestsApiService) {
        this.currentUserService = currentUserService;
        this.digestsApiService = digestsApiService;
    }

    @Override
    public DigestActionPanel doDigestAction(UUID digestId, DigestPanelAction action, ActionRequest actionRequest) {
        UUID userId = currentUserService.requireUserId();
        return digestsApiService.doDigestAction(digestId, action, userId);
    }

    @Override
    public Digest getDigest(UUID id, UUID digestId) {
        UUID userId = currentUserService.requireUserId();
        return digestsApiService.getDigest(userId, id, digestId);
    }

    @Override
    public List<DigestSummary> listDigests(UUID id) {
        UUID userId = currentUserService.requireUserId();
        return digestsApiService.listDigests(userId, id);
    }

    @Override
    public Digest patchDigestItems(UUID id, UUID digestId, DigestItemsPatch digestItemsPatch) {
        UUID userId = currentUserService.requireUserId();
        return digestsApiService.patchDigestItems(userId, id, digestId, digestItemsPatch);
    }

    @Override
    public DigestSummary startDigest(UUID id, @Nullable StartDigestRequest startDigestRequest) {
        UUID userId = currentUserService.requireUserId();
        return digestsApiService.startDigest(userId, id, startDigestRequest);
    }
}