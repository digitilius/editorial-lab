// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.mapper;

import com.digitilius.editoriallab.api.dto.ArticleDto;
import com.digitilius.editoriallab.api.dto.ArticleRefDto;
import com.digitilius.editoriallab.api.dto.DraftDto;
import com.digitilius.editoriallab.api.dto.MemberRefDto;
import com.digitilius.editoriallab.api.dto.OfficeRefDto;
import com.digitilius.editoriallab.api.dto.TextVersionDto;
import com.digitilius.editoriallab.api.dto.TextVersionSummaryDto;
import com.digitilius.editoriallab.api.dto.VersionDiffBlockDto;
import com.digitilius.editoriallab.api.dto.VersionDiffDto;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticleSource;
import com.digitilius.editoriallab.entity.ArticleState;
import com.digitilius.editoriallab.entity.AuthorKind;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.TextVersion;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.entity.VersionReason;
import com.digitilius.editoriallab.service.DraftState;
import com.digitilius.editoriallab.service.VersionDiffResult;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.Objects;
import java.util.UUID;

@Component("editlab_ArticleApiMapper")
public class ArticleApiMapper {

    private final ObjectMapper objectMapper;

    public ArticleApiMapper(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public ArticleDto toArticleDto(Article article, UUID currentUserId) {
        EditorialOffice office = article.getOffice();
        OfficeRefDto officeRef = toOfficeRef(office);
        TextVersion current = article.getCurrentVersion();
        return new ArticleDto(
                article.getId(),
                article.getNumber(),
                officeRef,
                article.getTitle(),
                toApiState(article.getState()),
                toApiSource(article.getSource()),
                toMemberRef(article.getAuthor()),
                toMemberRef(article.getCurrentAssignee()),
                article.getRequirementsText(),
                article.getDeadline(),
                current == null ? null : toVersionSummary(current),
                Boolean.TRUE.equals(article.getWorkingDraftDirty()),
                canEdit(article, currentUserId),
                article.getPublishedAt(),
                article.getPublishedUrl(),
                article.getRejectReason());
    }

    public ArticleRefDto toArticleRef(Article article) {
        return new ArticleRefDto(
                article.getId(),
                article.getTitle(),
                toOfficeRef(article.getOffice()),
                toApiState(article.getState()));
    }

    public DraftDto toDraftDto(UUID articleId, DraftState state) {
        return new DraftDto(
                articleId,
                state.draftRevision(),
                parseDocument(state.documentJson()),
                state.dirty(),
                state.savedAt());
    }

    public TextVersionSummaryDto toVersionSummary(TextVersion version) {
        return new TextVersionSummaryDto(
                version.getId(),
                version.getNumber(),
                toApiReason(version.getReason()),
                toApiAuthorKind(version.getAuthorKind()),
                version.getModel(),
                version.getComment(),
                toMemberRef(version.getCommittedBy()),
                version.getCreatedDate(),
                version.getHash());
    }

    public TextVersionDto toVersionDto(TextVersion version) {
        TextVersionSummaryDto summary = toVersionSummary(version);
        return new TextVersionDto(
                summary.id(),
                summary.number(),
                summary.reason(),
                summary.authorKind(),
                summary.model(),
                summary.comment(),
                summary.committedBy(),
                summary.createdAt(),
                summary.hash(),
                parseDocument(version.getDocument()));
    }

    public VersionDiffDto toVersionDiff(VersionDiffResult result) {
        return new VersionDiffDto(
                result.from(),
                result.to(),
                result.blocks().stream()
                        .map(block -> new VersionDiffBlockDto(
                                block.blockId(),
                                block.change().getId(),
                                toApiAuthorKind(block.authorKind())))
                        .toList());
    }

    @Nullable
    public static ArticleState stateFromApi(@Nullable String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return switch (value) {
            case "assignment" -> ArticleState.ASSIGNMENT;
            case "draft" -> ArticleState.DRAFT;
            case "review" -> ArticleState.REVIEW;
            case "meaningClosed" -> ArticleState.MEANING_CLOSED;
            case "readyToRelease" -> ArticleState.READY_TO_RELEASE;
            case "published" -> ArticleState.PUBLISHED;
            case "rejected" -> ArticleState.REJECTED;
            default -> throw new IllegalArgumentException("Unknown article state: " + value);
        };
    }

    @Nullable
    public static ArticleSource sourceFromApi(@Nullable String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        ArticleSource source = ArticleSource.fromId(value);
        if (source == null) {
            throw new IllegalArgumentException("Unknown article source: " + value);
        }
        return source;
    }

    public static String toApiState(@Nullable ArticleState state) {
        if (state == null) {
            return null;
        }
        return switch (state) {
            case ASSIGNMENT -> "assignment";
            case DRAFT -> "draft";
            case REVIEW -> "review";
            case MEANING_CLOSED -> "meaningClosed";
            case READY_TO_RELEASE -> "readyToRelease";
            case PUBLISHED -> "published";
            case REJECTED -> "rejected";
            case VERIFIED -> throw outOfMvpContract(state);
            case AGREED -> throw outOfMvpContract(state);
            case CORRECTED -> throw outOfMvpContract(state);
        };
    }

    private static IllegalStateException outOfMvpContract(ArticleState state) {
        return new IllegalStateException(
                "Article state %s is outside the MVP API contract".formatted(state.name()));
    }

    private static String toApiSource(@Nullable ArticleSource source) {
        return source == null ? null : source.getId();
    }

    private static String toApiReason(@Nullable VersionReason reason) {
        return reason == null ? null : reason.getId();
    }

    @Nullable
    private static String toApiAuthorKind(@Nullable AuthorKind authorKind) {
        return authorKind == null ? null : authorKind.getId();
    }

    private OfficeRefDto toOfficeRef(@Nullable EditorialOffice office) {
        if (office == null) {
            return null;
        }
        return new OfficeRefDto(office.getId(), office.getName(), office.getSlug());
    }

    @Nullable
    private MemberRefDto toMemberRef(@Nullable Membership membership) {
        if (membership == null) {
            return null;
        }
        User user = membership.getUser();
        MembershipRole role = membership.getRole();
        return new MemberRefDto(
                membership.getId(),
                user == null ? null : user.getId(),
                fullName(user),
                role == null ? null : role.getId());
    }

    @Nullable
    private static String fullName(@Nullable User user) {
        if (user == null) {
            return null;
        }
        String first = user.getFirstName();
        String last = user.getLastName();
        if (first == null || first.isBlank()) {
            return last == null || last.isBlank() ? user.getUsername() : last.trim();
        }
        if (last == null || last.isBlank()) {
            return first.trim();
        }
        return (first.trim() + " " + last.trim()).trim();
    }

    private static boolean canEdit(Article article, UUID currentUserId) {
        Membership assignee = article.getCurrentAssignee();
        if (assignee == null || assignee.getUser() == null
                || !Objects.equals(currentUserId, assignee.getUser().getId())) {
            return false;
        }
        ArticleState state = article.getState();
        return state == ArticleState.DRAFT || state == ArticleState.REVIEW;
    }

    private JsonNode parseDocument(@Nullable String json) {
        if (json == null || json.isBlank()) {
            return objectMapper.createObjectNode();
        }
        try {
            return objectMapper.readTree(json);
        } catch (JacksonException exception) {
            throw new IllegalStateException("Stored document is invalid JSON", exception);
        }
    }
}