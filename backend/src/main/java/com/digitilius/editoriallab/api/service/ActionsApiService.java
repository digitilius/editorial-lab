// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.service;

import com.digitilius.editoriallab.api.generated.model.ArticleState;
import com.digitilius.editoriallab.api.generated.model.WorkAction;
import com.digitilius.editoriallab.api.generated.model.WorkActionType;
import com.digitilius.editoriallab.api.mapper.ArticleApiMapper;
import com.digitilius.editoriallab.process.MyActionsService;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * {@code GET /actions}: "my actions" across offices.
 */
@Service
public class ActionsApiService {

    private final MyActionsService myActionsService;
    private final OfficeAccessService officeAccessService;
    private final ArticleApiMapper articleApiMapper;

    public ActionsApiService(MyActionsService myActionsService,
                             OfficeAccessService officeAccessService,
                             ArticleApiMapper articleApiMapper) {
        this.myActionsService = myActionsService;
        this.officeAccessService = officeAccessService;
        this.articleApiMapper = articleApiMapper;
    }

    public List<WorkAction> list(UUID userId,
                                 @Nullable UUID officeId,
                                 @Nullable ArticleState state,
                                 @Nullable LocalDate deadlineBefore) {
        if (officeId != null) {
            officeAccessService.requireActiveMembership(userId, officeId);
        }
        return myActionsService.list(userId, officeId, ArticleApiMapper.stateFromApi(state), deadlineBefore).stream()
                .map(this::toApi)
                .toList();
    }

    private WorkAction toApi(com.digitilius.editoriallab.entity.WorkAction action) {
        WorkAction model = new WorkAction(
                action.getId(),
                articleApiMapper.toArticleRef(action.getArticle()),
                WorkActionType.fromValue(action.getActionType().getId()),
                action.getCreatedAt());
        model.deadline(action.getArticle().getDeadline());
        return model;
    }
}
