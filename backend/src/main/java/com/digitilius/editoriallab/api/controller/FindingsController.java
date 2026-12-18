// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.controller;

import com.digitilius.editoriallab.api.generated.api.FindingsApi;
import com.digitilius.editoriallab.api.generated.model.DecideFindingsBatchRequest;
import com.digitilius.editoriallab.api.generated.model.Discussion;
import com.digitilius.editoriallab.api.generated.model.Finding;
import com.digitilius.editoriallab.api.generated.model.FindingCreate;
import com.digitilius.editoriallab.api.generated.model.FindingDecision;
import com.digitilius.editoriallab.api.generated.model.FindingSeverity;
import com.digitilius.editoriallab.api.generated.model.FindingStatus;
import com.digitilius.editoriallab.api.generated.model.FindingType;
import com.digitilius.editoriallab.api.generated.model.PostDiscussionRequest;
import com.digitilius.editoriallab.api.service.FindingsApiService;
import com.digitilius.editoriallab.api.service.ManualFindingsApiService;
import com.digitilius.editoriallab.security.CurrentUserService;
import org.springframework.lang.Nullable;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
public class FindingsController implements FindingsApi {

    private final CurrentUserService currentUserService;
    private final FindingsApiService findingsApiService;
    private final ManualFindingsApiService manualFindingsApiService;

    public FindingsController(
            CurrentUserService currentUserService,
            FindingsApiService findingsApiService,
            ManualFindingsApiService manualFindingsApiService) {
        this.currentUserService = currentUserService;
        this.findingsApiService = findingsApiService;
        this.manualFindingsApiService = manualFindingsApiService;
    }

    @Override
    public List<Finding> listFindings(
            UUID id,
            @Nullable UUID version,
            @Nullable FindingType type,
            @Nullable FindingSeverity severity,
            @Nullable FindingStatus status) {
        UUID userId = currentUserService.requireUserId();
        return findingsApiService.listFindings(userId, id, version, type, severity, status);
    }

    @Override
    public Finding createFinding(UUID id, FindingCreate findingCreate) {
        UUID userId = currentUserService.requireUserId();
        return manualFindingsApiService.createFinding(userId, id, findingCreate);
    }

    @Override
    public Finding decideFinding(UUID id, FindingDecision findingDecision) {
        UUID userId = currentUserService.requireUserId();
        return findingsApiService.decideFinding(userId, id, findingDecision);
    }

    @Override
    public List<Finding> decideFindingsBatch(DecideFindingsBatchRequest decideFindingsBatchRequest) {
        UUID userId = currentUserService.requireUserId();
        return findingsApiService.decideFindingsBatch(userId, decideFindingsBatchRequest);
    }

    @Override
    public List<Discussion> listDiscussion(UUID id) {
        UUID userId = currentUserService.requireUserId();
        return manualFindingsApiService.listDiscussion(userId, id);
    }

    @Override
    public Discussion postDiscussion(UUID id, PostDiscussionRequest postDiscussionRequest) {
        UUID userId = currentUserService.requireUserId();
        return manualFindingsApiService.postDiscussion(userId, id, postDiscussionRequest);
    }
}
