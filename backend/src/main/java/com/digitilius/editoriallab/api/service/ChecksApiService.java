// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.service;

import com.digitilius.editoriallab.api.error.ApiException;
import com.digitilius.editoriallab.api.error.ErrorCode;
import com.digitilius.editoriallab.api.generated.model.CheckRun;
import com.digitilius.editoriallab.api.generated.model.RunRequest;
import com.digitilius.editoriallab.api.generated.model.RunScope;
import com.digitilius.editoriallab.api.mapper.ApiMapperSupport;
import com.digitilius.editoriallab.api.mapper.CheckRunApiMapper;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.CheckType;
import com.digitilius.editoriallab.entity.FindingSeverity;
import com.digitilius.editoriallab.entity.FindingStatus;
import com.digitilius.editoriallab.security.NotOfficeMemberException;
import com.digitilius.editoriallab.service.ArticleNotFoundException;
import com.digitilius.editoriallab.service.ArticleService;
import com.digitilius.editoriallab.service.CheckRunNotFoundException;
import com.digitilius.editoriallab.service.CheckRunService;
import com.digitilius.editoriallab.service.MembershipService;
import io.jmix.core.DataManager;
import io.jmix.core.FetchPlan;
import io.jmix.core.FetchPlans;
import io.jmix.core.entity.KeyValueEntity;
import org.springframework.http.HttpStatus;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service("editlab_ChecksApiService")
public class ChecksApiService {

    private static final List<Integer> OPEN_FINDING_STATUSES = List.of(
            FindingStatus.OPEN.getId(),
            FindingStatus.IN_PROGRESS.getId());

    private final ArticleService articleService;
    private final MembershipService membershipService;
    private final CheckRunService checkRunService;
    private final CheckRunApiMapper checkRunApiMapper;
    private final DataManager dataManager;
    private final FetchPlan checkRunFetchPlan;

    public ChecksApiService(
            ArticleService articleService,
            MembershipService membershipService,
            CheckRunService checkRunService,
            CheckRunApiMapper checkRunApiMapper,
            DataManager dataManager,
            FetchPlans fetchPlans) {
        this.articleService = articleService;
        this.membershipService = membershipService;
        this.checkRunService = checkRunService;
        this.checkRunApiMapper = checkRunApiMapper;
        this.dataManager = dataManager;
        this.checkRunFetchPlan = fetchPlans.builder(com.digitilius.editoriallab.entity.CheckRun.class)
                .addFetchPlan(FetchPlan.BASE)
                .add("article", FetchPlan.INSTANCE_NAME)
                .add("textVersion", version -> version
                        .addFetchPlan(FetchPlan.BASE)
                        .add("committedBy", membership -> membership
                                .addFetchPlan(FetchPlan.BASE)
                                .add("user", user -> user.addFetchPlan(FetchPlan.BASE)))
                        .add("handoverFrom", membership -> membership
                                .addFetchPlan(FetchPlan.BASE)
                                .add("user", user -> user.addFetchPlan(FetchPlan.BASE)))
                        .add("handoverTo", membership -> membership
                                .addFetchPlan(FetchPlan.BASE)
                                .add("user", user -> user.addFetchPlan(FetchPlan.BASE))))
                .add("initiator", initiator -> initiator
                        .addFetchPlan(FetchPlan.BASE)
                        .add("user", user -> user.addFetchPlan(FetchPlan.BASE)))
                .build();
    }

    @Transactional
    public List<CheckRun> startRuns(UUID userId, UUID articleId, RunRequest runRequest) {
        validateRunRequest(runRequest);
        List<CheckType> types = mapCheckTypes(runRequest.getTypes());
        com.digitilius.editoriallab.entity.RunScope scope = mapScope(runRequest.getScope());
        boolean selfCheck = Boolean.TRUE.equals(runRequest.getSelfCheck());

        Article article = articleService.get(articleId)
                .orElseThrow(() -> new ArticleNotFoundException(articleId));
        UUID membershipId = membershipService
                .findMembershipId(userId, article.getOffice().getId())
                .orElseThrow(NotOfficeMemberException::new);

        List<com.digitilius.editoriallab.entity.CheckRun> created =
                checkRunService.enqueue(articleId, types, scope, selfCheck, membershipId);
        return mapRuns(reloadRuns(created));
    }

    /**
     * Returns all check runs for the article (full history), newest first; see entities.md passport semantics.
     */
    @Transactional(readOnly = true)
    public List<CheckRun> getPassport(UUID userId, UUID articleId) {
        ensureArticleVisible(articleId);
        List<com.digitilius.editoriallab.entity.CheckRun> runs = dataManager
                .load(com.digitilius.editoriallab.entity.CheckRun.class)
                .query("select r from editlab_CheckRun r "
                        + "where r.article.id = :articleId "
                        + "order by r.createdDate desc, r.id desc")
                .parameter("articleId", articleId)
                .fetchPlan(checkRunFetchPlan)
                .list();
        return mapRuns(runs);
    }

    @Transactional(readOnly = true)
    public CheckRun getRun(UUID userId, UUID runId) {
        com.digitilius.editoriallab.entity.CheckRun run = dataManager
                .load(com.digitilius.editoriallab.entity.CheckRun.class)
                .id(runId)
                .fetchPlan(checkRunFetchPlan)
                .optional()
                .orElseThrow(() -> new CheckRunNotFoundException(runId));
        Map<String, Integer> counts = loadFindingCounts(List.of(runId)).getOrDefault(runId, Map.of());
        return checkRunApiMapper.toCheckRun(run, counts);
    }

    private List<CheckRun> mapRuns(List<com.digitilius.editoriallab.entity.CheckRun> runs) {
        if (runs.isEmpty()) {
            return List.of();
        }
        List<UUID> runIds = runs.stream().map(com.digitilius.editoriallab.entity.CheckRun::getId).toList();
        Map<UUID, Map<String, Integer>> findingCounts = loadFindingCounts(runIds);
        return checkRunApiMapper.toCheckRuns(runs, findingCounts);
    }

    private List<com.digitilius.editoriallab.entity.CheckRun> reloadRuns(
            List<com.digitilius.editoriallab.entity.CheckRun> created) {
        if (created.isEmpty()) {
            return List.of();
        }
        List<UUID> ids = created.stream().map(com.digitilius.editoriallab.entity.CheckRun::getId).toList();
        Map<UUID, com.digitilius.editoriallab.entity.CheckRun> byId = new HashMap<>();
        dataManager.load(com.digitilius.editoriallab.entity.CheckRun.class)
                .ids(ids)
                .fetchPlan(checkRunFetchPlan)
                .list()
                .forEach(run -> byId.put(run.getId(), run));
        List<com.digitilius.editoriallab.entity.CheckRun> ordered = new ArrayList<>(created.size());
        for (com.digitilius.editoriallab.entity.CheckRun run : created) {
            com.digitilius.editoriallab.entity.CheckRun reloaded = byId.get(run.getId());
            if (reloaded != null) {
                ordered.add(reloaded);
            }
        }
        return ordered;
    }

    private Map<UUID, Map<String, Integer>> loadFindingCounts(List<UUID> runIds) {
        if (runIds.isEmpty()) {
            return Map.of();
        }
        var loader = dataManager
                .loadValues("select f.run.id, f.severity, count(f) from editlab_Finding f "
                        + "where f.run.id in :runIds and f.status in :openStatuses "
                        + "group by f.run.id, f.severity")
                .properties("runId", "severity", "cnt");
        loader.parameter("runIds", runIds);
        loader.parameter("openStatuses", OPEN_FINDING_STATUSES);
        List<KeyValueEntity> rows = loader.list();

        Map<UUID, Map<String, Integer>> result = new HashMap<>();
        for (KeyValueEntity row : rows) {
            UUID runId = row.getValue("runId");
            Integer severityId = row.getValue("severity");
            Long count = row.getValue("cnt");
            if (runId == null || severityId == null || count == null) {
                continue;
            }
            FindingSeverity severity = FindingSeverity.fromId(severityId);
            String apiKey = ApiMapperSupport.severityToApi(severity);
            if (apiKey == null) {
                continue;
            }
            result.computeIfAbsent(runId, ignored -> new LinkedHashMap<>())
                    .put(apiKey, count.intValue());
        }
        return result;
    }

    private void ensureArticleVisible(UUID articleId) {
        articleService.get(articleId).orElseThrow(() -> new ArticleNotFoundException(articleId));
    }

    private static void validateRunRequest(RunRequest runRequest) {
        if (runRequest == null
                || runRequest.getTypes() == null
                || runRequest.getTypes().isEmpty()) {
            throw validation("types must not be empty");
        }
    }

    private static List<CheckType> mapCheckTypes(
            List<com.digitilius.editoriallab.api.generated.model.CheckType> apiTypes) {
        List<CheckType> types = new ArrayList<>(apiTypes.size());
        for (com.digitilius.editoriallab.api.generated.model.CheckType apiType : apiTypes) {
            if (apiType == null) {
                throw validation("types must not contain null");
            }
            CheckType entityType = CheckType.fromId(apiType.getValue());
            if (entityType == null) {
                throw validation("Unknown check type: " + apiType.getValue());
            }
            types.add(entityType);
        }
        return types;
    }

    @Nullable
    private static com.digitilius.editoriallab.entity.RunScope mapScope(@Nullable RunScope scope) {
        if (scope == null) {
            return null;
        }
        com.digitilius.editoriallab.entity.RunScope entityScope =
                com.digitilius.editoriallab.entity.RunScope.fromId(scope.getValue());
        if (entityScope == null) {
            throw validation("Unknown run scope: " + scope.getValue());
        }
        return entityScope;
    }

    private static ApiException validation(String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.VALIDATION, message);
    }
}