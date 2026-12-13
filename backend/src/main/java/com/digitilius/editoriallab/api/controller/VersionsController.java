// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.controller;

import com.digitilius.editoriallab.api.dto.TextVersionDto;
import com.digitilius.editoriallab.api.dto.VersionDiffDto;
import com.digitilius.editoriallab.api.service.ArticlesApiService;
import com.digitilius.editoriallab.api.service.CurrentUserService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/versions")
public class VersionsController {

    private final CurrentUserService currentUserService;
    private final ArticlesApiService articlesApiService;

    public VersionsController(CurrentUserService currentUserService,
                              ArticlesApiService articlesApiService) {
        this.currentUserService = currentUserService;
        this.articlesApiService = articlesApiService;
    }

    @GetMapping("/{id}")
    public TextVersionDto getVersion(@PathVariable UUID id) {
        UUID userId = currentUserService.requireUserId();
        return articlesApiService.getVersion(userId, id);
    }

    @GetMapping("/{from}/diff/{to}")
    public VersionDiffDto diffVersions(@PathVariable UUID from, @PathVariable UUID to) {
        UUID userId = currentUserService.requireUserId();
        return articlesApiService.diffVersions(userId, from, to);
    }
}