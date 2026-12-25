// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.service;

import com.digitilius.editoriallab.api.generated.model.ArticleState;
import com.digitilius.editoriallab.api.generated.model.WorkAction;
import com.digitilius.editoriallab.api.generated.model.WorkActionType;
import com.digitilius.editoriallab.api.generated.model.OfficeRef;
import com.digitilius.editoriallab.api.generated.model.WorkSubjectType;
import com.digitilius.editoriallab.api.mapper.ArticleApiMapper;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.process.MyActionsService;
import io.jmix.core.DataManager;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import com.digitilius.editoriallab.entity.Article;

import java.util.HashMap;

/**
 * {@code GET /actions}: "my actions" across offices.
 */
@Service
public class ActionsApiService {

    private final MyActionsService myActionsService;
    private final OfficeAccessService officeAccessService;
    private final ArticleApiMapper articleApiMapper;
    private final DataManager dataManager;

    public ActionsApiService(MyActionsService myActionsService,
                             OfficeAccessService officeAccessService,
                             ArticleApiMapper articleApiMapper,
                             DataManager dataManager) {
        this.myActionsService = myActionsService;
        this.officeAccessService = officeAccessService;
        this.articleApiMapper = articleApiMapper;
        this.dataManager = dataManager;
    }

    public List<WorkAction> list(UUID userId,
                                 @Nullable UUID officeId,
                                 @Nullable WorkSubjectType subjectType,
                                 @Nullable ArticleState state,
                                 @Nullable LocalDate deadlineBefore) {
        if (officeId != null) {
            officeAccessService.requireActiveMembership(userId, officeId);
        }
        com.digitilius.editoriallab.entity.WorkSubjectType entitySubject = subjectTypeFromApi(subjectType);
        List<com.digitilius.editoriallab.entity.WorkAction> rows =
                myActionsService.list(userId, officeId, entitySubject,
                        ArticleApiMapper.stateFromApi(state), deadlineBefore);
        Map<UUID, LocalDate> deadlines = loadDeadlines(rows);
        return rows.stream().map(row -> toApi(row, deadlines)).toList();
    }

    private Map<UUID, LocalDate> loadDeadlines(List<com.digitilius.editoriallab.entity.WorkAction> rows) {
        List<UUID> articleIds = rows.stream()
                .filter(a -> a.getSubjectType() == com.digitilius.editoriallab.entity.WorkSubjectType.ARTICLE)
                .map(com.digitilius.editoriallab.entity.WorkAction::getSubjectId)
                .distinct()
                .toList();
        if (articleIds.isEmpty()) {
            return Map.of();
        }
        List<Article> articles = dataManager.load(Article.class)
                .query("select a from editlab_Article a where a.id in :ids")
                .parameter("ids", articleIds)
                .list();
        Map<UUID, LocalDate> map = new HashMap<>();
        for (Article article : articles) {
            map.put(article.getId(), article.getDeadline());
        }
        return map;
    }

    private WorkAction toApi(com.digitilius.editoriallab.entity.WorkAction action, Map<UUID, LocalDate> deadlines) {
        WorkAction model = new WorkAction(
                action.getId(),
                toApiSubjectType(action.getSubjectType()),
                action.getSubjectId(),
                action.getSubjectTitle(),
                WorkActionType.fromValue(action.getActionType().getId()),
                action.getCreatedAt());
        EditorialOffice office = action.getOffice();
        if (office != null) {
            OfficeRef officeRef = new OfficeRef(office.getId(), office.getName());
            officeRef.slug(office.getSlug());
            model.office(officeRef);
        }
        if (action.getSubjectType() == com.digitilius.editoriallab.entity.WorkSubjectType.ARTICLE) {
            model.deadline(deadlines.get(action.getSubjectId()));
        } else {
            model.deadline(null);
        }
        return model;
    }

    @Nullable
    private static com.digitilius.editoriallab.entity.WorkSubjectType subjectTypeFromApi(
            @Nullable WorkSubjectType subjectType) {
        if (subjectType == null) {
            return null;
        }
        return com.digitilius.editoriallab.entity.WorkSubjectType.fromId(subjectType.getValue());
    }

    private static WorkSubjectType toApiSubjectType(com.digitilius.editoriallab.entity.WorkSubjectType type) {
        return WorkSubjectType.fromValue(type.getId());
    }
}