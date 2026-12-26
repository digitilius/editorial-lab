// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.mapper;

import com.digitilius.editoriallab.api.generated.model.Anchor;
import com.digitilius.editoriallab.api.generated.model.ClaimStatus;
import com.digitilius.editoriallab.api.generated.model.Finding;
import com.digitilius.editoriallab.api.generated.model.FindingSeverity;
import com.digitilius.editoriallab.api.generated.model.FindingStatus;
import com.digitilius.editoriallab.api.generated.model.FindingSuggestion;
import com.digitilius.editoriallab.api.generated.model.FindingType;
import com.digitilius.editoriallab.api.generated.model.SourceKind;
import com.digitilius.editoriallab.api.generated.model.SourceRef;
import com.digitilius.editoriallab.checks.model.Suggestion;
import com.digitilius.editoriallab.entity.CheckRun;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.Source;
import org.openapitools.jackson.nullable.JsonNullable;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.util.List;
import java.util.UUID;

@Component("editlab_FindingApiMapper")
public class FindingApiMapper {

    private final ArticleApiMapper articleApiMapper;
    private final ObjectMapper objectMapper;

    public FindingApiMapper(ArticleApiMapper articleApiMapper, ObjectMapper objectMapper) {
        this.articleApiMapper = articleApiMapper;
        this.objectMapper = objectMapper;
    }

    public List<Finding> toFindings(
            List<com.digitilius.editoriallab.entity.Finding> entities,
            java.util.Map<UUID, List<com.digitilius.editoriallab.entity.Anchor>> anchorsByFindingId,
            java.util.Map<UUID, List<Source>> sourcesByFindingId) {
        return entities.stream()
                .map(entity -> toFinding(
                        entity,
                        anchorsByFindingId.getOrDefault(entity.getId(), List.of()),
                        sourcesByFindingId.getOrDefault(entity.getId(), List.of())))
                .toList();
    }

    public Finding toFinding(
            com.digitilius.editoriallab.entity.Finding entity,
            List<com.digitilius.editoriallab.entity.Anchor> anchors,
            List<Source> sources) {
        FindingType apiType = FindingType.fromValue(entity.getType().getId());
        String severityApi = ApiMapperSupport.severityToApi(entity.getSeverity());
        FindingSeverity apiSeverity = severityApi == null
                ? null
                : FindingSeverity.fromValue(severityApi);
        Finding model = new Finding(
                entity.getId(),
                apiType,
                apiSeverity,
                toApiFindingStatus(entity.getStatus()),
                entity.getTitle(),
                entity.getAutoFix(),
                anchors.stream().map(this::toAnchor).toList());

        CheckRun run = entity.getRun();
        if (run != null) {
            model.setRunId(JsonNullable.of(run.getId()));
        } else {
            model.setRunId(JsonNullable.of(null));
        }

        if (entity.getExplanation() != null) {
            model.setExplanation(entity.getExplanation());
        }
        applySuggestion(model, entity.getSuggestion());

        com.digitilius.editoriallab.entity.ClaimStatus claimStatus = entity.getClaimStatus();
        if (claimStatus != null) {
            model.setClaimStatus(JsonNullable.of(toApiClaimStatus(claimStatus)));
        }
        if (entity.getRequirementQuote() != null) {
            model.setRequirementQuote(JsonNullable.of(entity.getRequirementQuote()));
        }

        model.setPlaceNotFound(entity.getPlaceNotFound());
        model.setNeedsRecheck(entity.getNeedsRecheck());

        if (!sources.isEmpty()) {
            model.setSources(sources.stream().map(this::toSourceRef).toList());
        }

        Membership decidedBy = entity.getDecidedBy();
        if (decidedBy != null) {
            model.setDecidedBy(JsonNullable.of(articleApiMapper.toMemberRef(decidedBy)));
        }
        if (entity.getDecidedAt() != null) {
            model.setDecidedAt(JsonNullable.of(entity.getDecidedAt()));
        }
        if (entity.getDecisionComment() != null) {
            model.setDecisionComment(JsonNullable.of(entity.getDecisionComment()));
        }

        Membership createdBy = entity.getCreatedByMembership();
        if (createdBy != null) {
            model.setCreatedBy(JsonNullable.of(articleApiMapper.toMemberRef(createdBy)));
        }

        if (entity.getGlossaryEntry() != null) {
            model.setGlossaryEntryId(JsonNullable.of(entity.getGlossaryEntry().getId()));
        }

        return model;
    }

    private void applySuggestion(Finding model, @Nullable String suggestionJson) {
        if (suggestionJson == null || suggestionJson.isBlank()) {
            model.setSuggestion(JsonNullable.of(null));
            return;
        }
        try {
            Suggestion parsed = objectMapper.readValue(suggestionJson, Suggestion.class);
            model.setSuggestion(JsonNullable.of(new FindingSuggestion(parsed.replace())));
        } catch (JacksonException e) {
            throw new IllegalStateException("Invalid finding suggestion JSON for finding " + model.getId(), e);
        }
    }

    private Anchor toAnchor(com.digitilius.editoriallab.entity.Anchor entity) {
        Anchor anchor = new Anchor(
                entity.getTextVersion().getId(),
                entity.getBlockId(),
                entity.getStartOffset(),
                entity.getEndOffset(),
                entity.getQuote(),
                toApiAnchorStatus(entity.getStatus()));
        if (entity.getPrefix() != null) {
            anchor.setPrefix(entity.getPrefix());
        }
        if (entity.getSuffix() != null) {
            anchor.setSuffix(entity.getSuffix());
        }
        return anchor;
    }

    private SourceRef toSourceRef(Source entity) {
        SourceRef ref = new SourceRef(SourceKind.fromValue(entity.getKind().getId()));
        if (entity.getUrl() != null && !entity.getUrl().isBlank()) {
            ref.setUrl(JsonNullable.of(URI.create(entity.getUrl())));
        } else {
            ref.setUrl(JsonNullable.of(null));
        }
        if (entity.getTitle() != null) {
            ref.setTitle(entity.getTitle());
        }
        if (entity.getSnippet() != null) {
            ref.setSnippet(entity.getSnippet());
        }
        if (entity.getSourceDocumentId() != null) {
            ref.setSourceDocumentId(JsonNullable.of(entity.getSourceDocumentId()));
        } else {
            ref.setSourceDocumentId(JsonNullable.of(null));
        }
        return ref;
    }

    public static FindingStatus toApiFindingStatus(com.digitilius.editoriallab.entity.FindingStatus status) {
        if (status == null) {
            throw new IllegalArgumentException("finding status is required");
        }
        return switch (status) {
            case OPEN -> FindingStatus.OPEN;
            case IN_PROGRESS -> FindingStatus.IN_PROGRESS;
            case ACCEPTED -> FindingStatus.ACCEPTED;
            case REJECTED -> FindingStatus.REJECTED;
            case WITHDRAWN -> FindingStatus.WITHDRAWN;
            case OUTDATED -> FindingStatus.OUTDATED;
        };
    }

    public static com.digitilius.editoriallab.entity.FindingStatus findingStatusFromApi(FindingStatus status) {
        return switch (status) {
            case OPEN -> com.digitilius.editoriallab.entity.FindingStatus.OPEN;
            case IN_PROGRESS -> com.digitilius.editoriallab.entity.FindingStatus.IN_PROGRESS;
            case ACCEPTED -> com.digitilius.editoriallab.entity.FindingStatus.ACCEPTED;
            case REJECTED -> com.digitilius.editoriallab.entity.FindingStatus.REJECTED;
            case WITHDRAWN -> com.digitilius.editoriallab.entity.FindingStatus.WITHDRAWN;
            case OUTDATED -> com.digitilius.editoriallab.entity.FindingStatus.OUTDATED;
        };
    }

    static com.digitilius.editoriallab.api.generated.model.AnchorStatus toApiAnchorStatus(
            com.digitilius.editoriallab.entity.AnchorStatus status) {
        return switch (status) {
            case EXACT -> com.digitilius.editoriallab.api.generated.model.AnchorStatus.EXACT;
            case RELOCATED -> com.digitilius.editoriallab.api.generated.model.AnchorStatus.RELOCATED;
            case LOST -> com.digitilius.editoriallab.api.generated.model.AnchorStatus.LOST;
        };
    }

    static ClaimStatus toApiClaimStatus(com.digitilius.editoriallab.entity.ClaimStatus status) {
        return switch (status) {
            case LIKELY_FALSE -> ClaimStatus.LIKELY_FALSE;
            case UNVERIFIED -> ClaimStatus.UNVERIFIED;
            case CONFIRMED_WEB -> ClaimStatus.CONFIRMED_WEB;
            case CONFIRMED_SOURCE -> ClaimStatus.CONFIRMED_SOURCE;
        };
    }
}