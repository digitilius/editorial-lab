// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.service;

import com.digitilius.editoriallab.api.error.ApiException;
import com.digitilius.editoriallab.api.error.ErrorCode;
import com.digitilius.editoriallab.api.generated.model.Discussion;
import com.digitilius.editoriallab.api.generated.model.Finding;
import com.digitilius.editoriallab.api.generated.model.FindingCreate;
import com.digitilius.editoriallab.api.generated.model.FindingCreateAnchorsInner;
import com.digitilius.editoriallab.api.generated.model.FindingSeverity;
import com.digitilius.editoriallab.api.generated.model.PostDiscussionRequest;
import com.digitilius.editoriallab.api.mapper.ApiMapperSupport;
import com.digitilius.editoriallab.api.mapper.DiscussionApiMapper;
import com.digitilius.editoriallab.checks.anchor.AnchorBoundsException;
import com.digitilius.editoriallab.checks.anchor.AnchorResolver;
import com.digitilius.editoriallab.checks.anchor.ResolvedAnchor;
import com.digitilius.editoriallab.checks.input.CheckInputService;
import com.digitilius.editoriallab.checks.model.AnchorDraft;
import com.digitilius.editoriallab.document.DocumentTextIndex;
import com.digitilius.editoriallab.entity.Anchor;
import com.digitilius.editoriallab.entity.AnchorStatus;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.FindingStatus;
import com.digitilius.editoriallab.entity.FindingType;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.TextVersion;
import com.digitilius.editoriallab.service.ArticleNotFoundException;
import com.digitilius.editoriallab.service.ArticleService;
import com.digitilius.editoriallab.service.FindingNotFoundException;
import com.digitilius.editoriallab.service.MembershipService;
import io.jmix.core.DataManager;
import io.jmix.core.FetchPlan;
import io.jmix.core.FetchPlans;
import io.jmix.core.SaveContext;
import org.springframework.http.HttpStatus;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service("editlab_ManualFindingsApiService")
public class ManualFindingsApiService {

    private static final int TITLE_MAX_LENGTH = 255;

    private final ArticleService articleService;
    private final DataManager dataManager;
    private final CheckInputService checkInputService;
    private final OfficeAccessService officeAccessService;
    private final MembershipService membershipService;
    private final FindingsApiService findingsApiService;
    private final DiscussionApiMapper discussionApiMapper;
    private final FetchPlan articleFetchPlan;
    private final FetchPlan discussionFetchPlan;

    public ManualFindingsApiService(
            ArticleService articleService,
            DataManager dataManager,
            CheckInputService checkInputService,
            OfficeAccessService officeAccessService,
            MembershipService membershipService,
            FindingsApiService findingsApiService,
            DiscussionApiMapper discussionApiMapper,
            FetchPlans fetchPlans) {
        this.articleService = articleService;
        this.dataManager = dataManager;
        this.checkInputService = checkInputService;
        this.officeAccessService = officeAccessService;
        this.membershipService = membershipService;
        this.findingsApiService = findingsApiService;
        this.discussionApiMapper = discussionApiMapper;
        this.articleFetchPlan = fetchPlans.builder(Article.class)
                .addFetchPlan(FetchPlan.BASE)
                .add("office", office -> office.addFetchPlan(FetchPlan.BASE))
                .add("currentVersion", tv -> tv.addFetchPlan(FetchPlan.BASE))
                .build();
        this.discussionFetchPlan = fetchPlans.builder(com.digitilius.editoriallab.entity.Discussion.class)
                .addFetchPlan(FetchPlan.BASE)
                .add("author", author -> author
                        .addFetchPlan(FetchPlan.BASE)
                        .add("user", user -> user.addFetchPlan(FetchPlan.BASE)))
                .add("parent", parent -> parent.addFetchPlan(FetchPlan.BASE))
                .build();
    }

    @Transactional
    public Finding createFinding(UUID userId, UUID articleId, FindingCreate body) {
        Article article = articleService.get(articleId)
                .orElseThrow(() -> new ArticleNotFoundException(articleId));
        officeAccessService.requireActiveMembership(userId, article.getOffice().getId());
        article = dataManager.load(Article.class)
                .id(articleId)
                .fetchPlan(articleFetchPlan)
                .one();

        String title = body.getTitle() == null ? "" : body.getTitle().trim();
        if (title.isEmpty()) {
            throw validation("title is required");
        }
        if (title.length() > TITLE_MAX_LENGTH) {
            throw validation("title is too long");
        }

        FindingType type = FindingType.fromId(body.getType().getValue());
        if (type == null) {
            throw validation("unsupported finding type");
        }

        com.digitilius.editoriallab.entity.FindingSeverity severity =
                resolveSeverity(body.getSeverity());
        String explanation = normalizeExplanation(body.getExplanation());

        List<FindingCreateAnchorsInner> anchorItems = body.getAnchors();
        if (anchorItems == null) {
            anchorItems = List.of();
        }
        TextVersion currentVersion = article.getCurrentVersion();
        if (!anchorItems.isEmpty() && currentVersion == null) {
            throw unprocessable("anchors require a committed article version");
        }

        List<ResolvedAnchor> resolvedAnchors = new ArrayList<>();
        DocumentTextIndex textIndex = null;
        Map<String, Integer> blockOrder = Map.of();
        if (!anchorItems.isEmpty()) {
            textIndex = checkInputService.indexTextVersion(currentVersion);
            blockOrder = buildBlockOrder(textIndex);
            for (FindingCreateAnchorsInner item : anchorItems) {
                resolvedAnchors.add(resolveAnchorItem(item, textIndex));
            }
            resolvedAnchors = sortResolvedAnchors(resolvedAnchors, blockOrder);
        }

        Membership membership = activeMembership(userId, article.getOffice().getId());

        com.digitilius.editoriallab.entity.Finding finding = dataManager.create(
                com.digitilius.editoriallab.entity.Finding.class);
        finding.setArticle(article);
        finding.setOffice(article.getOffice());
        finding.setType(type);
        finding.setSeverity(severity);
        finding.setTitle(title);
        finding.setExplanation(explanation);
        finding.setStatus(FindingStatus.OPEN);
        finding.setAutoFix(false);
        finding.setPlaceNotFound(false);
        finding.setNeedsRecheck(false);
        finding.setFingerprint(null);
        finding.setCreatedByMembership(membership);

        SaveContext saveContext = new SaveContext().saving(finding);
        if (currentVersion != null && !resolvedAnchors.isEmpty()) {
            for (ResolvedAnchor resolved : resolvedAnchors) {
                Anchor anchor = dataManager.create(Anchor.class);
                anchor.setFinding(finding);
                anchor.setOffice(article.getOffice());
                anchor.setTextVersion(currentVersion);
                anchor.setBlockId(resolved.blockId());
                anchor.setStartOffset(resolved.startOffset());
                anchor.setEndOffset(resolved.endOffset());
                anchor.setQuote(resolved.quote());
                anchor.setPrefix(resolved.prefix());
                anchor.setSuffix(resolved.suffix());
                anchor.setStatus(AnchorStatus.EXACT);
                saveContext.saving(anchor);
            }
        }
        dataManager.save(saveContext);
        return findingsApiService.toFindingResponse(findingsApiService.reloadFindingEntity(finding.getId()));
    }

    @Transactional(readOnly = true)
    public List<Discussion> listDiscussion(UUID userId, UUID findingId) {
        com.digitilius.editoriallab.entity.Finding finding = findingsApiService.loadFindingEntity(findingId);
        officeAccessService.requireActiveMembership(userId, finding.getOffice().getId());
        List<com.digitilius.editoriallab.entity.Discussion> rows =
                dataManager.load(com.digitilius.editoriallab.entity.Discussion.class)
                .query("select d from editlab_Discussion d where d.finding.id = :findingId "
                        + "order by d.createdDate asc, d.id asc")
                .parameter("findingId", findingId)
                .fetchPlan(discussionFetchPlan)
                .list();
        return rows.stream().map(discussionApiMapper::toDiscussion).toList();
    }

    @Transactional
    public Discussion postDiscussion(UUID userId, UUID findingId, PostDiscussionRequest body) {
        com.digitilius.editoriallab.entity.Finding finding = findingsApiService.loadFindingEntity(findingId);
        officeAccessService.requireActiveMembership(userId, finding.getOffice().getId());
        Membership membership = activeMembership(userId, finding.getOffice().getId());

        com.digitilius.editoriallab.entity.Discussion parentEntity = null;
        UUID parentId = body.getParent();
        if (parentId != null) {
            parentEntity = dataManager.load(com.digitilius.editoriallab.entity.Discussion.class)
                    .id(parentId)
                    .fetchPlan(fetchPlan -> fetchPlan
                            .addFetchPlan(FetchPlan.BASE)
                            .add("finding", f -> f.addFetchPlan(FetchPlan.BASE)))
                    .optional()
                    .orElseThrow(() -> new FindingNotFoundException(parentId));
            com.digitilius.editoriallab.entity.Finding parentFinding = parentEntity.getFinding();
            if (parentFinding == null || !findingId.equals(parentFinding.getId())) {
                throw new FindingNotFoundException(parentId);
            }
        }

        com.digitilius.editoriallab.entity.Discussion discussion =
                dataManager.create(com.digitilius.editoriallab.entity.Discussion.class);
        discussion.setArticle(finding.getArticle());
        discussion.setOffice(finding.getOffice());
        discussion.setFinding(finding);
        discussion.setAuthor(membership);
        discussion.setText(body.getText());
        discussion.setParent(parentEntity);
        discussion.setResolved(false);
        dataManager.save(discussion);

        com.digitilius.editoriallab.entity.Discussion saved =
                dataManager.load(com.digitilius.editoriallab.entity.Discussion.class)
                .id(discussion.getId())
                .fetchPlan(discussionFetchPlan)
                .one();
        return discussionApiMapper.toDiscussion(saved);
    }

    private ResolvedAnchor resolveAnchorItem(FindingCreateAnchorsInner item, DocumentTextIndex textIndex) {
        try {
            return AnchorResolver.resolveByOffsets(
                    new AnchorDraft.ByOffsets(item.getBlockId(), item.getStart(), item.getEnd()),
                    textIndex);
        } catch (AnchorBoundsException e) {
            throw unprocessable(e.getMessage());
        }
    }

    private static com.digitilius.editoriallab.entity.FindingSeverity resolveSeverity(
            @Nullable FindingSeverity severity) {
        if (severity == null) {
            return com.digitilius.editoriallab.entity.FindingSeverity.ADVISORY;
        }
        com.digitilius.editoriallab.entity.FindingSeverity mapped =
                ApiMapperSupport.severityFromApi(severity.getValue());
        if (mapped == null) {
            throw validation("unsupported severity");
        }
        return mapped;
    }

    @Nullable
    private static String normalizeExplanation(@Nullable String explanation) {
        if (explanation == null || explanation.isBlank()) {
            return null;
        }
        return explanation;
    }

    private Membership activeMembership(UUID userId, UUID officeId) {
        return membershipService.findActiveMembership(userId, officeId)
                .orElseThrow(() -> new ApiException(
                        HttpStatus.FORBIDDEN, ErrorCode.NO_MEMBERSHIP, "No active membership in this office"));
    }

    private static ApiException validation(String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.VALIDATION, message);
    }

    private static ApiException unprocessable(String message) {
        return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, ErrorCode.VALIDATION, message);
    }

    private static Map<String, Integer> buildBlockOrder(DocumentTextIndex index) {
        Map<String, Integer> order = new HashMap<>();
        int i = 0;
        for (var block : index.blocks()) {
            order.putIfAbsent(block.blockId(), i++);
        }
        return order;
    }

    private static List<ResolvedAnchor> sortResolvedAnchors(
            List<ResolvedAnchor> anchors, Map<String, Integer> blockOrder) {
        if (anchors.size() < 2) {
            return anchors;
        }
        List<ResolvedAnchor> sorted = new ArrayList<>(anchors);
        sorted.sort(Comparator
                .comparingInt((ResolvedAnchor a) -> blockOrder.getOrDefault(a.blockId(), Integer.MAX_VALUE))
                .thenComparingInt(ResolvedAnchor::startOffset));
        return sorted;
    }
}