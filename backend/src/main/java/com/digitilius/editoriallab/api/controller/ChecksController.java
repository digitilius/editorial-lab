// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.controller;

import com.digitilius.editoriallab.api.generated.api.ChecksApi;
import com.digitilius.editoriallab.api.generated.model.CheckRun;
import com.digitilius.editoriallab.api.generated.model.RunRequest;
import com.digitilius.editoriallab.api.service.ChecksApiService;
import com.digitilius.editoriallab.security.CurrentUserService;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
public class ChecksController implements ChecksApi {

    private final CurrentUserService currentUserService;
    private final ChecksApiService checksApiService;

    public ChecksController(CurrentUserService currentUserService, ChecksApiService checksApiService) {
        this.currentUserService = currentUserService;
        this.checksApiService = checksApiService;
    }

    @Override
    public List<CheckRun> getPassport(UUID id) {
        UUID userId = currentUserService.requireUserId();
        return checksApiService.getPassport(userId, id);
    }

    @Override
    public CheckRun getRun(UUID id) {
        UUID userId = currentUserService.requireUserId();
        return checksApiService.getRun(userId, id);
    }

    @Override
    public List<CheckRun> startRuns(UUID id, RunRequest runRequest) {
        UUID userId = currentUserService.requireUserId();
        return checksApiService.startRuns(userId, id, runRequest);
    }
}