// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.service;

import com.digitilius.editoriallab.api.error.ApiException;
import com.digitilius.editoriallab.api.error.ErrorCode;
import com.digitilius.editoriallab.api.generated.model.DecideFindingsBatchRequest;
import com.digitilius.editoriallab.api.generated.model.Finding;
import com.digitilius.editoriallab.api.generated.model.FindingDecision;
import com.digitilius.editoriallab.api.generated.model.FindingSeverity;
import com.digitilius.editoriallab.api.generated.model.FindingStatus;
import com.digitilius.editoriallab.api.generated.model.FindingType;
import com.digitilius.editoriallab.api.mapper.ApiMapperSupport;
import com.digitilius.editoriallab.api.mapper.FindingApiMapper;
import com.digitilius.editoriallab.api.support.FindingCheckTypeSupport;
import com.digitilius.editoriallab.checks.input.CheckInputService;
import com.digitilius.editoriallab.document.DocumentTextIndex;
import com.digitilius.editoriallab.document.IntRange;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticleState;
import com.digitilius.editoriallab.entity.CheckType;
import com.digitilius.editoriallab.entity.EventType;
import com.digitilius.editoriallab.entity.EditorialMemory;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.MemoryDecision;
import com.digitilius.editoriallab.entity.MemoryScope;
import com.digitilius.editoriallab.entity.Source;
import com.digitilius.editoriallab.entity.TextVersion;
import com.digitilius.editoriallab.service.ArticleNotFoundException;
import com.digitilius.editoriallab.service.ArticleService;
import com.digitilius.editoriallab.service.EventLog;
import com.digitilius.editoriallab.service.FindingConflictException;
import com.digitilius.editoriallab.service.FindingNotFoundException;
import com.digitilius.editoriallab.service.MembershipService;
import com.digitilius.editoriallab.service.VersionNotFoundException;
import com.digitilius.editoriallab.service.VersionService;
import org.springframework.http.HttpStatus;
import io.jmix.core.DataManager;
import io.jmix.core.FetchPlan;
import io.jmix.core.FetchPlans;
import io.jmix.core.entity.KeyValueEntity;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service("editlab_FindingsApiService")
public class FindingsApiService {

    private final ArticleService articleService;
    private final VersionService versionService;
    private final FindingApiMapper findingApiMapper;
    private final DataManager dataManager;
    private final CheckInputService checkInputService;
    private final OfficeAccessService officeAccessService;
    private final MembershipService membershipService;
    private final EventLog eventLog;
    private final FetchPlan findingFetchPlan;
    private final FetchPlan anchorFetchPlan;

    public FindingsApiService(
            ArticleService articleService,
            VersionService versionService,
            FindingApiMapper findingApiMapper,
            DataManager dataManager,
            CheckInputService checkInputService,
            OfficeAccessService officeAccessService,
            MembershipService membershipService,
            EventLog eventLog,
            FetchPlans fetchPlans) {
        this.articleService = articleService;
        this.versionService = versionService;
        this.findingApiMapper = findingApiMapper;
        this.dataManager = dataManager;
        this.checkInputService = checkInputService;
        this.officeAccessService = officeAccessService;
        this.membershipService = membershipService;
        this.eventLog = eventLog;
        this.findingFetchPlan = fetchPlans.builder(com.digitilius.editoriallab.entity.Finding.class)
                .addFetchPlan(FetchPlan.BASE)
                .add("article", article -> article
                        .addFetchPlan(FetchPlan.BASE)
                        .add("author", author -> author.addFetchPlan(FetchPlan.BASE))
                        .add("currentVersion", tv -> tv.addFetchPlan(FetchPlan.BASE)))
                .add("office", office -> office.addFetchPlan(FetchPlan.BASE))
                .add("run", run -> run
                        .addFetchPlan(FetchPlan.BASE)
                        .add("textVersion", tv -> tv.addFetchPlan(FetchPlan.BASE)))
                .add("decidedBy", membership -> membership
                        .addFetchPlan(FetchPlan.BASE)
                        .add("user", user -> user.addFetchPlan(FetchPlan.BASE)))
                .add("createdByMembership", membership -> membership
                        .addFetchPlan(FetchPlan.BASE)
                        .add("user", user -> user.addFetchPlan(FetchPlan.BASE)))
                .build();
        this.anchorFetchPlan = fetchPlans.builder(com.digitilius.editoriallab.entity.Anchor.class)
                .addFetchPlan(FetchPlan.BASE)
                .add("textVersion", tv -> tv.addFetchPlan(FetchPlan.BASE))
                .build();
    }

    @Transactional(readOnly = true)
    public List<Finding> listFindings(
            UUID userId,
            UUID articleId,
            @Nullable UUID versionParam,
            @Nullable FindingType type,
            @Nullable FindingSeverity severity,
            @Nullable FindingStatus status) {
        Article article = articleService.get(articleId)
                .orElseThrow(() -> new ArticleNotFoundException(articleId));

        TextVersion targetVersion = resolveTargetVersion(article, articleId, versionParam);
        if (targetVersion == null) {
            return List.of();
        }
        UUID targetVersionId = targetVersion.getId();
        int targetNumber = targetVersion.getNumber();
        OffsetDateTime targetCreatedAt = targetVersion.getCreatedDate();

        List<com.digitilius.editoriallab.entity.Finding> candidates = loadFindings(
                articleId, type, severity, status);
        if (candidates.isEmpty()) {
            return List.of();
        }

        List<UUID> findingIds = candidates.stream()
                .map(com.digitilius.editoriallab.entity.Finding::getId)
                .toList();

        Map<UUID, List<com.digitilius.editoriallab.entity.Anchor>> anchorsOnTarget =
                loadAnchorsOnTarget(findingIds, targetVersionId);
        Map<UUID, Integer> minAnchorVersionNumber = loadMinAnchorVersionNumbers(findingIds);
        Map<UUID, Integer> totalAnchorCounts = loadTotalAnchorCounts(findingIds);
        Map<UUID, List<Source>> sourcesByFinding = loadSources(findingIds);

        DocumentTextIndex textIndex = checkInputService.indexTextVersion(targetVersion);
        Map<String, Integer> blockOrder = buildBlockOrder(textIndex);

        List<com.digitilius.editoriallab.entity.Finding> included = new ArrayList<>();
        Map<UUID, Integer> documentPositions = new HashMap<>();

        for (com.digitilius.editoriallab.entity.Finding finding : candidates) {
            UUID findingId = finding.getId();
            int totalAnchors = totalAnchorCounts.getOrDefault(findingId, 0);
            boolean hasAnchorOnTarget = anchorsOnTarget.containsKey(findingId);
            if (!shouldInclude(
                    finding,
                    targetNumber,
                    targetCreatedAt,
                    minAnchorVersionNumber.get(findingId),
                    totalAnchors,
                    hasAnchorOnTarget)) {
                continue;
            }
            List<com.digitilius.editoriallab.entity.Anchor> sortedAnchors =
                    sortAnchors(anchorsOnTarget.getOrDefault(findingId, List.of()), blockOrder);
            anchorsOnTarget.put(findingId, sortedAnchors);
            documentPositions.put(findingId, minDocumentPosition(sortedAnchors, textIndex));
            included.add(finding);
        }

        included.sort(Comparator
                .comparingInt((com.digitilius.editoriallab.entity.Finding f) ->
                        documentPositions.getOrDefault(f.getId(), Integer.MAX_VALUE))
                .thenComparingInt(FindingsApiService::severitySortKey)
                .thenComparing(f -> f.getCreatedDate() == null ? OffsetDateTime.MIN : f.getCreatedDate())
                .thenComparing(com.digitilius.editoriallab.entity.Finding::getId));

        return findingApiMapper.toFindings(included, anchorsOnTarget, sourcesByFinding);
    }

    @Transactional
    public Finding decideFinding(UUID userId, UUID findingId, FindingDecision decisionBody) {
        com.digitilius.editoriallab.entity.Finding finding = loadFindingEntity(findingId);
        officeAccessService.requireActiveMembership(userId, finding.getOffice().getId());
        Map<UUID, MemoryScope> rememberScopes = resolveRememberScopes(userId, List.of(finding), decisionBody);
        ensureOpen(finding);
        if (shouldRemember(decisionBody)) {
            validateRememberCanStore(finding);
        }
        Membership membership = activeMembership(userId, finding.getOffice().getId());
        applyDecision(finding, decisionBody, membership);
        if (shouldRemember(decisionBody)) {
            writeMemoryIfNeeded(finding, membership, rememberScopes.get(finding.getId()));
        }
        dataManager.save(finding);
        appendFindingDecidedEvent(finding, decisionBody, membership);
        return toFindingResponse(reloadFindingEntity(finding.getId()));
    }

    @Transactional
    public List<Finding> decideFindingsBatch(UUID userId, DecideFindingsBatchRequest request) {
        List<UUID> requestedIds = request.getFindingIds();
        FindingDecision decisionBody = request.getDecision();
        if (requestedIds.isEmpty()) {
            resolveRememberScopes(userId, List.of(), decisionBody);
            return List.of();
        }
        LinkedHashSet<UUID> uniqueIds = new LinkedHashSet<>(requestedIds);
        Map<UUID, com.digitilius.editoriallab.entity.Finding> byId = loadFindingsByIds(uniqueIds);
        for (UUID id : uniqueIds) {
            if (!byId.containsKey(id)) {
                throw new FindingNotFoundException(id);
            }
        }
        Collection<com.digitilius.editoriallab.entity.Finding> findings = byId.values();
        Map<UUID, MemoryScope> rememberScopes = resolveRememberScopes(userId, findings, decisionBody);
        if (shouldRemember(decisionBody)) {
            for (com.digitilius.editoriallab.entity.Finding finding : findings) {
                validateRememberCanStore(finding);
            }
        }
        for (com.digitilius.editoriallab.entity.Finding finding : findings) {
            ensureOpen(finding);
        }
        Map<UUID, Finding> responses = new LinkedHashMap<>();
        for (UUID id : uniqueIds) {
            com.digitilius.editoriallab.entity.Finding finding = byId.get(id);
            officeAccessService.requireActiveMembership(userId, finding.getOffice().getId());
            Membership membership = activeMembership(userId, finding.getOffice().getId());
            applyDecision(finding, decisionBody, membership);
            if (shouldRemember(decisionBody)) {
                writeMemoryIfNeeded(finding, membership, rememberScopes.get(finding.getId()));
            }
            dataManager.save(finding);
            appendFindingDecidedEvent(finding, decisionBody, membership);
            responses.put(id, toFindingResponse(reloadFindingEntity(finding.getId())));
        }
        return requestedIds.stream().map(responses::get).toList();
    }

    com.digitilius.editoriallab.entity.Finding loadFindingEntity(UUID findingId) {
        return dataManager.load(com.digitilius.editoriallab.entity.Finding.class)
                .id(findingId)
                .fetchPlan(findingFetchPlan)
                .optional()
                .orElseThrow(() -> new FindingNotFoundException(findingId));
    }

    com.digitilius.editoriallab.entity.Finding reloadFindingEntity(UUID findingId) {
        return dataManager.load(com.digitilius.editoriallab.entity.Finding.class)
                .id(findingId)
                .fetchPlan(findingFetchPlan)
                .one();
    }

    private Map<UUID, com.digitilius.editoriallab.entity.Finding> loadFindingsByIds(Set<UUID> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        List<com.digitilius.editoriallab.entity.Finding> loaded = dataManager
                .load(com.digitilius.editoriallab.entity.Finding.class)
                .query("select f from editlab_Finding f where f.id in :ids")
                .parameter("ids", ids)
                .fetchPlan(findingFetchPlan)
                .list();
        Map<UUID, com.digitilius.editoriallab.entity.Finding> byId = new LinkedHashMap<>();
        for (com.digitilius.editoriallab.entity.Finding finding : loaded) {
            byId.put(finding.getId(), finding);
        }
        return byId;
    }

    Finding toFindingResponse(com.digitilius.editoriallab.entity.Finding finding) {
        Article article = finding.getArticle();
        TextVersion currentVersion = article == null ? null : article.getCurrentVersion();
        UUID findingId = finding.getId();
        if (currentVersion == null) {
            Map<UUID, List<Source>> sources = loadSources(List.of(findingId));
            return findingApiMapper.toFinding(finding, List.of(), sources.getOrDefault(findingId, List.of()));
        }
        Map<UUID, List<com.digitilius.editoriallab.entity.Anchor>> anchorsOnTarget =
                loadAnchorsOnTarget(List.of(findingId), currentVersion.getId());
        DocumentTextIndex textIndex = checkInputService.indexTextVersion(currentVersion);
        Map<String, Integer> blockOrder = buildBlockOrder(textIndex);
        List<com.digitilius.editoriallab.entity.Anchor> sortedAnchors =
                sortAnchors(anchorsOnTarget.getOrDefault(findingId, List.of()), blockOrder);
        Map<UUID, List<Source>> sources = loadSources(List.of(findingId));
        return findingApiMapper.toFinding(
                finding,
                sortedAnchors,
                sources.getOrDefault(findingId, List.of()));
    }

    private void appendFindingDecidedEvent(
            com.digitilius.editoriallab.entity.Finding finding,
            FindingDecision decisionBody,
            Membership membership) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("findingId", finding.getId().toString());
        payload.put("decision", decisionBody.getDecision().getValue());
        payload.put(
                "status",
                FindingApiMapper.toApiFindingStatus(finding.getStatus()).getValue());
        payload.put("remember", Boolean.TRUE.equals(decisionBody.getRemember()));
        eventLog.append(
                EventType.FINDING_DECIDED,
                finding.getOffice(),
                finding.getArticle(),
                membership,
                "Finding",
                finding.getId(),
                payload);
    }

    private void applyDecision(
            com.digitilius.editoriallab.entity.Finding finding,
            FindingDecision decisionBody,
            Membership membership) {
        com.digitilius.editoriallab.entity.FindingStatus newStatus =
                toEntityStatus(decisionBody.getDecision());
        finding.setStatus(newStatus);
        finding.setDecidedBy(membership);
        finding.setDecidedAt(OffsetDateTime.now());
        finding.setDecisionComment(normalizeComment(decisionBody.getComment()));
    }

    private void writeMemoryIfNeeded(
            com.digitilius.editoriallab.entity.Finding finding,
            Membership membership,
            MemoryScope scope) {
        String fingerprint = finding.getFingerprint().trim();
        CheckType checkType = FindingCheckTypeSupport.resolve(finding);
        if (checkType == null) {
            throw validation("check type cannot be determined for this finding");
        }
        boolean exists = memoryRowExists(finding, fingerprint, checkType, scope);
        if (exists) {
            return;
        }
        EditorialMemory memory = dataManager.create(EditorialMemory.class);
        memory.setOffice(finding.getOffice());
        memory.setFingerprint(fingerprint);
        memory.setCheckType(checkType);
        memory.setScope(scope);
        memory.setDecision(MemoryDecision.DO_NOT_SHOW);
        memory.setCreatedByMembership(membership);
        memory.setSourceFinding(finding);
        memory.setQuote(resolveMemoryQuote(finding));
        dataManager.save(memory);
    }

    @Nullable
    private String resolveMemoryQuote(com.digitilius.editoriallab.entity.Finding finding) {
        Article article = finding.getArticle();
        TextVersion current = article == null ? null : article.getCurrentVersion();
        if (current != null) {
            List<com.digitilius.editoriallab.entity.Anchor> anchors = dataManager
                    .load(com.digitilius.editoriallab.entity.Anchor.class)
                    .query("select a from editlab_Anchor a where a.finding.id = :findingId "
                            + "and a.textVersion.id = :versionId order by a.createdDate desc, a.id desc")
                    .parameter("findingId", finding.getId())
                    .parameter("versionId", current.getId())
                    .list();
            if (!anchors.isEmpty() && anchors.get(0).getQuote() != null) {
                return anchors.get(0).getQuote();
            }
        }
        return finding.getRequirementQuote();
    }

    private Map<UUID, MemoryScope> resolveRememberScopes(
            UUID userId,
            Collection<com.digitilius.editoriallab.entity.Finding> findings,
            FindingDecision decisionBody) {
        if (!Boolean.TRUE.equals(decisionBody.getRemember())) {
            return Map.of();
        }
        if (decisionBody.getDecision() != FindingDecision.DecisionEnum.REJECT) {
            throw validation("remember is only allowed with reject decision");
        }
        Map<UUID, MemoryScope> scopes = new LinkedHashMap<>();
        for (com.digitilius.editoriallab.entity.Finding finding : findings) {
            scopes.put(finding.getId(), resolveRememberScope(userId, finding));
        }
        return scopes;
    }

    private MemoryScope resolveRememberScope(UUID userId, com.digitilius.editoriallab.entity.Finding finding) {
        UUID officeId = finding.getOffice().getId();
        if (membershipService.findRole(userId, officeId).orElse(null) == MembershipRole.EDITOR) {
            return MemoryScope.OFFICE;
        }
        Membership caller = membershipService.findActiveMembership(userId, officeId)
                .orElseThrow(() -> new ApiException(
                        HttpStatus.FORBIDDEN, ErrorCode.NO_MEMBERSHIP, "No active membership in this office"));
        Article article = finding.getArticle();
        if (article != null
                && article.getState() == ArticleState.DRAFT
                && article.getAuthor() != null
                && caller.getId().equals(article.getAuthor().getId())) {
            return MemoryScope.ARTICLE;
        }
        if (!membershipService.isActiveMember(userId, officeId)) {
            throw new ApiException(HttpStatus.FORBIDDEN, ErrorCode.NO_MEMBERSHIP,
                    "No active membership in this office");
        }
        throw new ApiException(HttpStatus.FORBIDDEN, ErrorCode.ROLE_REQUIRED,
                "Editor role is required for this action");
    }

    private boolean memoryRowExists(
            com.digitilius.editoriallab.entity.Finding finding,
            String fingerprint,
            CheckType checkType,
            MemoryScope scope) {
        if (scope == MemoryScope.ARTICLE) {
            Article article = finding.getArticle();
            if (article == null) {
                return false;
            }
            return dataManager.load(EditorialMemory.class)
                    .query("select m from editlab_EditorialMemory m where m.office.id = :officeId "
                            + "and m.fingerprint = :fingerprint and m.checkType = :checkType and m.scope = :scope "
                            + "and m.sourceFinding.article.id = :articleId")
                    .parameter("officeId", finding.getOffice().getId())
                    .parameter("fingerprint", fingerprint)
                    .parameter("checkType", checkType.getId())
                    .parameter("scope", scope.getId())
                    .parameter("articleId", article.getId())
                    .optional()
                    .isPresent();
        }
        return dataManager.load(EditorialMemory.class)
                .query("select m from editlab_EditorialMemory m where m.office.id = :officeId "
                        + "and m.fingerprint = :fingerprint and m.checkType = :checkType and m.scope = :scope")
                .parameter("officeId", finding.getOffice().getId())
                .parameter("fingerprint", fingerprint)
                .parameter("checkType", checkType.getId())
                .parameter("scope", scope.getId())
                .optional()
                .isPresent();
    }

    private void validateRememberCanStore(com.digitilius.editoriallab.entity.Finding finding) {
        String fingerprint = finding.getFingerprint();
        if (fingerprint == null || fingerprint.isBlank()) {
            throw validation("fingerprint is required to remember this finding");
        }
        if (FindingCheckTypeSupport.resolve(finding) == null) {
            throw validation("check type cannot be determined for this finding");
        }
    }

    private static void ensureOpen(com.digitilius.editoriallab.entity.Finding finding) {
        com.digitilius.editoriallab.entity.FindingStatus status = finding.getStatus();
        if (status == null || !status.isOpen()) {
            throw new FindingConflictException("Finding is not open for a new decision: " + finding.getId());
        }
    }

    private Membership activeMembership(UUID userId, UUID officeId) {
        return membershipService.findActiveMembership(userId, officeId)
                .orElseThrow(() -> new ApiException(
                        HttpStatus.FORBIDDEN, ErrorCode.NO_MEMBERSHIP, "No active membership in this office"));
    }

    private static boolean shouldRemember(FindingDecision decisionBody) {
        return Boolean.TRUE.equals(decisionBody.getRemember())
                && decisionBody.getDecision() == FindingDecision.DecisionEnum.REJECT;
    }

    private static com.digitilius.editoriallab.entity.FindingStatus toEntityStatus(
            FindingDecision.DecisionEnum decision) {
        return switch (decision) {
            case ACCEPT -> com.digitilius.editoriallab.entity.FindingStatus.ACCEPTED;
            case REJECT -> com.digitilius.editoriallab.entity.FindingStatus.REJECTED;
            case WITHDRAW -> com.digitilius.editoriallab.entity.FindingStatus.WITHDRAWN;
        };
    }

    @Nullable
    private static String normalizeComment(@Nullable String comment) {
        if (comment == null || comment.isBlank()) {
            return null;
        }
        return comment;
    }

    private static ApiException validation(String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.VALIDATION, message);
    }

    @Nullable
    private TextVersion resolveTargetVersion(Article article, UUID articleId, @Nullable UUID versionParam) {
        if (versionParam == null) {
            return article.getCurrentVersion();
        }
        TextVersion version = versionService.get(versionParam)
                .orElseThrow(() -> new VersionNotFoundException(versionParam));
        if (!version.getArticle().getId().equals(articleId)) {
            throw new VersionNotFoundException(versionParam);
        }
        return version;
    }

    private List<com.digitilius.editoriallab.entity.Finding> loadFindings(
            UUID articleId,
            @Nullable FindingType type,
            @Nullable FindingSeverity severity,
            @Nullable FindingStatus status) {
        StringBuilder jpql = new StringBuilder("select f from editlab_Finding f where f.article.id = :articleId");
        Map<String, Object> params = new HashMap<>();
        params.put("articleId", articleId);
        if (type != null) {
            com.digitilius.editoriallab.entity.FindingType entityType =
                    com.digitilius.editoriallab.entity.FindingType.fromId(type.getValue());
            if (entityType == null) {
                return List.of();
            }
            jpql.append(" and f.type = :type");
            params.put("type", entityType.getId());
        }
        if (severity != null) {
            com.digitilius.editoriallab.entity.FindingSeverity entitySeverity =
                    ApiMapperSupport.severityFromApi(severity.getValue());
            jpql.append(" and f.severity = :severity");
            params.put("severity", entitySeverity.getId());
        }
        if (status != null) {
            jpql.append(" and f.status = :status");
            params.put("status", FindingApiMapper.findingStatusFromApi(status).getId());
        }
        var loader = dataManager.load(com.digitilius.editoriallab.entity.Finding.class)
                .query(jpql.toString())
                .fetchPlan(findingFetchPlan);
        params.forEach(loader::parameter);
        return loader.list();
    }

    private Map<UUID, List<com.digitilius.editoriallab.entity.Anchor>> loadAnchorsOnTarget(
            List<UUID> findingIds, UUID targetVersionId) {
        if (findingIds.isEmpty()) {
            return Map.of();
        }
        List<com.digitilius.editoriallab.entity.Anchor> anchors = dataManager
                .load(com.digitilius.editoriallab.entity.Anchor.class)
                .query("select a from editlab_Anchor a "
                        + "where a.finding.id in :findingIds and a.textVersion.id = :targetVersionId")
                .parameter("findingIds", findingIds)
                .parameter("targetVersionId", targetVersionId)
                .fetchPlan(anchorFetchPlan)
                .list();
        Map<UUID, List<com.digitilius.editoriallab.entity.Anchor>> grouped = new LinkedHashMap<>();
        for (com.digitilius.editoriallab.entity.Anchor anchor : anchors) {
            grouped.computeIfAbsent(anchor.getFinding().getId(), ignored -> new ArrayList<>()).add(anchor);
        }
        return grouped;
    }

    private Map<UUID, Integer> loadMinAnchorVersionNumbers(List<UUID> findingIds) {
        if (findingIds.isEmpty()) {
            return Map.of();
        }
        List<KeyValueEntity> rows = dataManager
                .loadValues("select a.finding.id, min(a.textVersion.number) "
                        + "from editlab_Anchor a where a.finding.id in :findingIds group by a.finding.id")
                .properties("findingId", "minNumber")
                .parameter("findingIds", findingIds)
                .list();
        Map<UUID, Integer> result = new HashMap<>();
        for (KeyValueEntity row : rows) {
            UUID findingId = row.getValue("findingId");
            Integer minNumber = row.getValue("minNumber");
            if (findingId != null && minNumber != null) {
                result.put(findingId, minNumber);
            }
        }
        return result;
    }

    private Map<UUID, Integer> loadTotalAnchorCounts(List<UUID> findingIds) {
        if (findingIds.isEmpty()) {
            return Map.of();
        }
        List<KeyValueEntity> rows = dataManager
                .loadValues("select a.finding.id, count(a) "
                        + "from editlab_Anchor a where a.finding.id in :findingIds group by a.finding.id")
                .properties("findingId", "cnt")
                .parameter("findingIds", findingIds)
                .list();
        Map<UUID, Integer> result = new HashMap<>();
        for (KeyValueEntity row : rows) {
            UUID findingId = row.getValue("findingId");
            Long count = row.getValue("cnt");
            if (findingId != null && count != null) {
                result.put(findingId, count.intValue());
            }
        }
        return result;
    }

    private Map<UUID, List<Source>> loadSources(List<UUID> findingIds) {
        if (findingIds.isEmpty()) {
            return Map.of();
        }
        List<Source> sources = dataManager.load(Source.class)
                .query("select s from editlab_Source s where s.finding.id in :findingIds "
                        + "order by s.createdDate asc, s.id asc")
                .parameter("findingIds", findingIds)
                .list();
        Map<UUID, List<Source>> grouped = new LinkedHashMap<>();
        for (Source source : sources) {
            grouped.computeIfAbsent(source.getFinding().getId(), ignored -> new ArrayList<>()).add(source);
        }
        return grouped;
    }

    private static boolean shouldInclude(
            com.digitilius.editoriallab.entity.Finding finding,
            int targetNumber,
            OffsetDateTime targetCreatedAt,
            @Nullable Integer minAnchorVersionNumber,
            int totalAnchorCount,
            boolean hasAnchorOnTarget) {
        Integer originNumber = originVersionNumber(finding, minAnchorVersionNumber);
        if (originNumber != null) {
            if (originNumber > targetNumber) {
                return false;
            }
        } else if (finding.getCreatedDate() != null && finding.getCreatedDate().isAfter(targetCreatedAt)) {
            return false;
        }
        return hasAnchorOnTarget || totalAnchorCount == 0;
    }

    @Nullable
    private static Integer originVersionNumber(
            com.digitilius.editoriallab.entity.Finding finding, @Nullable Integer minAnchorVersionNumber) {
        if (finding.getRun() != null && finding.getRun().getTextVersion() != null) {
            return finding.getRun().getTextVersion().getNumber();
        }
        if (minAnchorVersionNumber != null) {
            return minAnchorVersionNumber;
        }
        return null;
    }

    private static Map<String, Integer> buildBlockOrder(DocumentTextIndex index) {
        Map<String, Integer> order = new HashMap<>();
        int i = 0;
        for (var block : index.blocks()) {
            order.putIfAbsent(block.blockId(), i++);
        }
        return order;
    }

    private static List<com.digitilius.editoriallab.entity.Anchor> sortAnchors(
            List<com.digitilius.editoriallab.entity.Anchor> anchors, Map<String, Integer> blockOrder) {
        if (anchors.size() < 2) {
            return anchors;
        }
        List<com.digitilius.editoriallab.entity.Anchor> sorted = new ArrayList<>(anchors);
        sorted.sort(Comparator
                .comparingInt((com.digitilius.editoriallab.entity.Anchor a) ->
                        blockOrder.getOrDefault(a.getBlockId(), Integer.MAX_VALUE))
                .thenComparingInt(com.digitilius.editoriallab.entity.Anchor::getStartOffset)
                .thenComparing(com.digitilius.editoriallab.entity.Anchor::getId));
        return sorted;
    }

    private static int minDocumentPosition(
            List<com.digitilius.editoriallab.entity.Anchor> anchors, DocumentTextIndex index) {
        if (anchors.isEmpty()) {
            return Integer.MAX_VALUE;
        }
        int min = Integer.MAX_VALUE;
        for (com.digitilius.editoriallab.entity.Anchor anchor : anchors) {
            min = Math.min(min, plainStart(index, anchor.getBlockId(), anchor.getStartOffset()));
        }
        return min;
    }

    private static int plainStart(DocumentTextIndex index, String blockId, int startOffset) {
        IntRange range = index.blockRanges().get(blockId);
        return range == null ? 0 : range.start() + startOffset;
    }

    private static int severitySortKey(com.digitilius.editoriallab.entity.Finding finding) {
        com.digitilius.editoriallab.entity.FindingSeverity severity = finding.getSeverity();
        if (severity == com.digitilius.editoriallab.entity.FindingSeverity.MANDATORY) {
            return 0;
        }
        return 1;
    }
}