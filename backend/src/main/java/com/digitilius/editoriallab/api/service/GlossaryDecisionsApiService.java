// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.service;

import com.digitilius.editoriallab.api.error.ApiException;
import com.digitilius.editoriallab.api.error.ErrorCode;
import com.digitilius.editoriallab.api.generated.model.GlossaryDecision;
import com.digitilius.editoriallab.api.generated.model.GlossaryDecisionCreate;
import com.digitilius.editoriallab.api.generated.model.GlossaryDecisionValue;
import com.digitilius.editoriallab.api.mapper.ArticleApiMapper;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.DictionaryEntry;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.process.EngineException;
import com.digitilius.editoriallab.process.EngineProperties;
import com.digitilius.editoriallab.process.GlossaryTermApprovalProcessStarter;
import com.digitilius.editoriallab.service.MembershipService;
import com.digitilius.editoriallab.service.glossary.GlossaryDecisionService;
import io.jmix.core.DataManager;
import java.util.List;
import java.util.UUID;
import org.openapitools.jackson.nullable.JsonNullable;
import org.springframework.http.HttpStatus;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service("editlab_GlossaryDecisionsApiService")
public class GlossaryDecisionsApiService {

    private static final String BPMN_CONFLICT_DETAIL =
            "Use POST /glossary-entries/{entryId}/actions/{action} while glossaryTermApproval is active";

    private final DataManager dataManager;
    private final OfficeAccessService officeAccessService;
    private final GlossaryDecisionService glossaryDecisionService;
    private final GlossaryTermApprovalProcessStarter processStarter;
    private final EngineProperties engineProperties;
    private final ArticleApiMapper articleApiMapper;
    private final MembershipService membershipService;

    public GlossaryDecisionsApiService(DataManager dataManager,
                                       OfficeAccessService officeAccessService,
                                       GlossaryDecisionService glossaryDecisionService,
                                       GlossaryTermApprovalProcessStarter processStarter,
                                       EngineProperties engineProperties,
                                       ArticleApiMapper articleApiMapper,
                                       MembershipService membershipService) {
        this.dataManager = dataManager;
        this.officeAccessService = officeAccessService;
        this.glossaryDecisionService = glossaryDecisionService;
        this.processStarter = processStarter;
        this.engineProperties = engineProperties;
        this.articleApiMapper = articleApiMapper;
        this.membershipService = membershipService;
    }

    @Transactional(readOnly = true)
    public List<GlossaryDecision> list(UUID userId, UUID officeId, @Nullable UUID entryId, @Nullable UUID articleId) {
        officeAccessService.requireActiveMembership(userId, officeId);
        var query = new StringBuilder(
                "select d from editlab_GlossaryDecision d where d.office.id = :officeId ");
        if (entryId != null) {
            query.append("and d.entry.id = :entryId ");
        }
        if (articleId != null) {
            query.append("and d.article.id = :articleId ");
        }
        query.append("order by d.decidedAt desc");
        var load = dataManager.load(com.digitilius.editoriallab.entity.GlossaryDecision.class)
                .query(query.toString())
                .parameter("officeId", officeId);
        if (entryId != null) {
            load.parameter("entryId", entryId);
        }
        if (articleId != null) {
            load.parameter("articleId", articleId);
        }
        return load.list().stream().map(this::toApi).toList();
    }

    @Transactional
    public GlossaryDecision create(UUID userId, UUID officeId, GlossaryDecisionCreate body) {
        officeAccessService.requireEditor(userId, officeId);
        Membership editor = membershipService.findActiveMembership(userId, officeId)
                .orElseThrow(() -> new ApiException(HttpStatus.FORBIDDEN, ErrorCode.NO_MEMBERSHIP,
                        "No active membership in this office"));
        if (body.getEntryId() == null) {
            throw validation("entryId is required");
        }
        if (body.getDecision() == null) {
            throw validation("decision is required");
        }
        String decision = body.getDecision().getValue();
        GlossaryDecisionService.validateDecisionValue(decision);

        DictionaryEntry entry = glossaryDecisionService.loadEntryForOffice(body.getEntryId(), officeId);
        glossaryDecisionService.requirePendingReview(entry);

        UUID articleId = body.getArticleId() == null || !body.getArticleId().isPresent()
                ? null
                : body.getArticleId().get();
        Article article = resolveArticle(articleId, officeId);

        if (processStarter.hasActiveGlossaryProcess(officeId)) {
            if (!engineProperties.isEnabled()) {
                throw engineUnavailable();
            }
            try {
                processStarter.startIfNeeded(entry.getId());
            } catch (EngineException e) {
                throw engineUnavailable();
            }
            throw conflict(BPMN_CONFLICT_DETAIL);
        }

        com.digitilius.editoriallab.entity.GlossaryDecision saved = glossaryDecisionService.applyDecision(
                entry,
                article,
                decision,
                body.getRationale(),
                editor,
                null);
        return toApi(saved);
    }

    public void refuseStatusBypassIfBpmnActive(
            UUID officeId,
            com.digitilius.editoriallab.entity.DictionaryEntryStatus previousStatus,
            @Nullable com.digitilius.editoriallab.entity.DictionaryEntryStatus newStatus) {
        if (newStatus == null) {
            return;
        }
        if (previousStatus != com.digitilius.editoriallab.entity.DictionaryEntryStatus.PENDING_REVIEW) {
            return;
        }
        if (newStatus == com.digitilius.editoriallab.entity.DictionaryEntryStatus.PENDING_REVIEW) {
            return;
        }
        if (newStatus != com.digitilius.editoriallab.entity.DictionaryEntryStatus.APPROVED
                && newStatus != com.digitilius.editoriallab.entity.DictionaryEntryStatus.ARCHIVED) {
            return;
        }
        if (processStarter.hasActiveGlossaryProcess(officeId)) {
            throw conflict(BPMN_CONFLICT_DETAIL);
        }
    }

    @Nullable
    private Article resolveArticle(@Nullable UUID articleId, UUID officeId) {
        if (articleId == null) {
            return null;
        }
        Article article = dataManager.load(Article.class)
                .id(articleId)
                .fetchPlan(fp -> fp.add("office"))
                .optional()
                .orElseThrow(() -> notFound("Article not found"));
        if (article.getOffice() == null || !officeId.equals(article.getOffice().getId())) {
            throw validation("articleId does not belong to this office");
        }
        return article;
    }

    private GlossaryDecision toApi(com.digitilius.editoriallab.entity.GlossaryDecision entity) {
        GlossaryDecision model = new GlossaryDecision();
        model.setId(entity.getId());
        model.setEntryId(entity.getEntry().getId());
        if (entity.getArticle() != null) {
            model.setArticleId(JsonNullable.of(entity.getArticle().getId()));
        } else {
            model.setArticleId(JsonNullable.of(null));
        }
        model.setDecision(GlossaryDecisionValue.fromValue(entity.getDecision()));
        if (entity.getRationale() != null) {
            model.setRationale(entity.getRationale());
        }
        model.setDecidedAt(entity.getDecidedAt());
        if (entity.getDecidedBy() != null) {
            model.setDecidedBy(JsonNullable.of(articleApiMapper.toMemberRef(entity.getDecidedBy())));
        }
        if (entity.getSourceTaskId() != null) {
            model.setSourceTaskId(JsonNullable.of(entity.getSourceTaskId()));
        }
        return model;
    }

    private static ApiException validation(String detail) {
        return new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.VALIDATION, detail);
    }

    private static ApiException notFound(String detail) {
        return new ApiException(HttpStatus.NOT_FOUND, ErrorCode.NOT_FOUND, detail);
    }

    private static ApiException conflict(String detail) {
        return new ApiException(HttpStatus.CONFLICT, ErrorCode.CONFLICT, detail);
    }

    private static ApiException engineUnavailable() {
        return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, ErrorCode.ENGINE_UNAVAILABLE,
                "The process engine is unavailable, try again later");
    }
}