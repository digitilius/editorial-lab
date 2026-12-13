// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.controller;

import com.digitilius.editoriallab.api.dto.ArticleCreateDto;
import com.digitilius.editoriallab.api.dto.ArticleDto;
import com.digitilius.editoriallab.api.dto.ArticlePageDto;
import com.digitilius.editoriallab.api.dto.CommitVersionDto;
import com.digitilius.editoriallab.api.dto.DraftDto;
import com.digitilius.editoriallab.api.dto.DraftPutDto;
import com.digitilius.editoriallab.api.dto.TextVersionSummaryDto;
import com.digitilius.editoriallab.api.service.ArticlesApiService;
import com.digitilius.editoriallab.api.service.CurrentUserService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/articles")
public class ArticlesController {

    private final CurrentUserService currentUserService;
    private final ArticlesApiService articlesApiService;

    public ArticlesController(CurrentUserService currentUserService,
                              ArticlesApiService articlesApiService) {
        this.currentUserService = currentUserService;
        this.articlesApiService = articlesApiService;
    }

    @GetMapping
    public ArticlePageDto listArticles(@RequestParam(required = false) UUID office,
                                       @RequestParam(required = false) String state,
                                       @RequestParam(required = false) String q,
                                       @RequestParam(required = false) Integer page,
                                       @RequestParam(required = false) Integer size) {
        UUID userId = currentUserService.requireUserId();
        return articlesApiService.listArticles(userId, office, state, q, page, size);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ArticleDto createArticle(@RequestBody ArticleCreateDto body) {
        UUID userId = currentUserService.requireUserId();
        return articlesApiService.createArticle(userId, body);
    }

    @GetMapping("/{id}")
    public ArticleDto getArticle(@PathVariable UUID id) {
        UUID userId = currentUserService.requireUserId();
        return articlesApiService.getArticle(userId, id);
    }

    @PatchMapping("/{id}")
    public ArticleDto patchArticle(@PathVariable UUID id, @RequestBody JsonNode body) {
        UUID userId = currentUserService.requireUserId();
        return articlesApiService.patchArticle(userId, id, body);
    }

    @GetMapping("/{id}/draft")
    public DraftDto getDraft(@PathVariable UUID id) {
        UUID userId = currentUserService.requireUserId();
        return articlesApiService.getDraft(userId, id);
    }

    @PutMapping("/{id}/draft")
    public DraftDto putDraft(@PathVariable UUID id, @RequestBody DraftPutDto body) {
        UUID userId = currentUserService.requireUserId();
        return articlesApiService.putDraft(userId, id, body);
    }

    @PostMapping("/{id}/versions")
    @ResponseStatus(HttpStatus.CREATED)
    public TextVersionSummaryDto commitVersion(@PathVariable UUID id,
                                              @RequestBody(required = false) CommitVersionDto body) {
        UUID userId = currentUserService.requireUserId();
        return articlesApiService.commitVersion(userId, id, body);
    }

    @GetMapping("/{id}/versions")
    public List<TextVersionSummaryDto> listVersions(@PathVariable UUID id) {
        UUID userId = currentUserService.requireUserId();
        return articlesApiService.listVersions(userId, id);
    }
}