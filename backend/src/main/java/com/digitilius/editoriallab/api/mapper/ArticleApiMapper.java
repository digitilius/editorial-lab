// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.mapper;

import com.digitilius.editoriallab.api.generated.model.Article;
import com.digitilius.editoriallab.api.generated.model.ArticleRef;
import com.digitilius.editoriallab.api.generated.model.ArticleSource;
import com.digitilius.editoriallab.api.generated.model.ArticleState;
import com.digitilius.editoriallab.api.generated.model.AuthorKind;
import com.digitilius.editoriallab.api.generated.model.Draft;
import com.digitilius.editoriallab.api.generated.model.MemberRef;
import com.digitilius.editoriallab.api.generated.model.MembershipRole;
import com.digitilius.editoriallab.api.generated.model.OfficeRef;
import com.digitilius.editoriallab.api.generated.model.WorkMode;
import com.digitilius.editoriallab.api.generated.model.TextVersion;
import com.digitilius.editoriallab.api.generated.model.TextVersionSummary;
import com.digitilius.editoriallab.api.generated.model.VersionDiff;
import com.digitilius.editoriallab.api.generated.model.VersionDiffBlocksInner;
import com.digitilius.editoriallab.api.generated.model.VersionReason;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.service.DraftState;
import com.digitilius.editoriallab.service.VersionDiffResult;
import org.openapitools.jackson.nullable.JsonNullable;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Component("editlab_ArticleApiMapper")
public class ArticleApiMapper {

    private final ObjectMapper objectMapper;

    public ArticleApiMapper(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public Article toArticle(com.digitilius.editoriallab.entity.Article article, UUID currentUserId) {
        EditorialOffice office = article.getOffice();
        com.digitilius.editoriallab.entity.TextVersion current = article.getCurrentVersion();
        Article model = new Article(
                article.getId(),
                toOfficeRef(office),
                article.getTitle(),
                toApiState(article.getState()),
                toMemberRef(article.getAuthor()),
                article.getWorkingDraftDirty(),
                canEdit(article, currentUserId));
        // Null for translation articles created from digest selection (9.6).
        model.setSource(JsonNullable.of(toApiSource(article.getSource())));
        model.setNumber(article.getNumber());
        model.setCurrentAssignee(toMemberRef(article.getCurrentAssignee()));
        if (article.getRequirementsText() != null) {
            model.setRequirementsText(JsonNullable.of(article.getRequirementsText()));
        }
        if (article.getDeadline() != null) {
            model.setDeadline(JsonNullable.of(article.getDeadline()));
        }
        if (current != null) {
            model.setCurrentVersion(JsonNullable.of(toVersionSummary(current)));
        }
        if (article.getPublishedAt() != null) {
            model.setPublishedAt(JsonNullable.of(article.getPublishedAt()));
        }
        if (article.getPublishedUrl() != null && !article.getPublishedUrl().isBlank()) {
            model.setPublishedUrl(JsonNullable.of(URI.create(article.getPublishedUrl())));
        }
        if (article.getRejectReason() != null) {
            model.setRejectReason(JsonNullable.of(article.getRejectReason()));
        }
        if (article.getTranslationMode() != null) {
            model.setTranslationMode(
                    JsonNullable.of(DigestApiMapper.toApiTranslationMode(article.getTranslationMode())));
        }
        return model;
    }

    public ArticleRef toArticleRef(com.digitilius.editoriallab.entity.Article article) {
        ArticleRef ref = new ArticleRef(article.getId(), article.getTitle(), toApiState(article.getState()));
        ref.setOffice(toOfficeRef(article.getOffice()));
        return ref;
    }

    public Draft toDraft(UUID articleId, DraftState state) {
        Draft draft = new Draft(articleId, state.draftRevision(), parseDocumentMap(state.documentJson()), state.dirty());
        draft.setSavedAt(state.savedAt());
        return draft;
    }

    public TextVersionSummary toVersionSummary(com.digitilius.editoriallab.entity.TextVersion version) {
        TextVersionSummary summary = new TextVersionSummary(
                version.getId(),
                version.getNumber(),
                toApiReason(version.getReason()),
                toApiAuthorKind(version.getAuthorKind()),
                version.getCreatedDate());
        if (version.getModel() != null) {
            summary.setModel(JsonNullable.of(version.getModel()));
        }
        if (version.getComment() != null) {
            summary.setComment(JsonNullable.of(version.getComment()));
        }
        summary.setCommittedBy(toMemberRef(version.getCommittedBy()));
        summary.setHandoverFrom(JsonNullable.of(toMemberRef(version.getHandoverFrom())));
        summary.setHandoverTo(JsonNullable.of(toMemberRef(version.getHandoverTo())));
        summary.setHash(version.getHash());
        return summary;
    }

    public TextVersion toVersion(com.digitilius.editoriallab.entity.TextVersion version) {
        TextVersionSummary summary = toVersionSummary(version);
        TextVersion model = new TextVersion(
                summary.getId(),
                summary.getNumber(),
                summary.getReason(),
                summary.getAuthorKind(),
                summary.getCreatedAt(),
                parseDocumentMap(version.getDocument()));
        if (summary.getModel() != null && summary.getModel().isPresent()) {
            model.setModel(summary.getModel());
        }
        if (summary.getComment() != null && summary.getComment().isPresent()) {
            model.setComment(summary.getComment());
        }
        model.setHandoverFrom(summary.getHandoverFrom());
        model.setHandoverTo(summary.getHandoverTo());
        model.setCommittedBy(summary.getCommittedBy());
        model.setHash(summary.getHash());
        return model;
    }

    public VersionDiff toVersionDiff(VersionDiffResult result) {
        return new VersionDiff(
                result.from(),
                result.to(),
                result.blocks().stream()
                        .map(block -> {
                            VersionDiffBlocksInner item = new VersionDiffBlocksInner(
                                    block.blockId(),
                                    VersionDiffBlocksInner.ChangeEnum.fromValue(block.change().getId()));
                            item.setAuthorKind(toApiAuthorKind(block.authorKind()));
                            return item;
                        })
                        .toList());
    }

    @Nullable
    public static com.digitilius.editoriallab.entity.ArticleState stateFromApi(@Nullable ArticleState value) {
        if (value == null) {
            return null;
        }
        return switch (value) {
            case ASSIGNMENT -> com.digitilius.editoriallab.entity.ArticleState.ASSIGNMENT;
            case DRAFT -> com.digitilius.editoriallab.entity.ArticleState.DRAFT;
            case REVIEW -> com.digitilius.editoriallab.entity.ArticleState.REVIEW;
            case MEANING_CLOSED -> com.digitilius.editoriallab.entity.ArticleState.MEANING_CLOSED;
            case READY_TO_RELEASE -> com.digitilius.editoriallab.entity.ArticleState.READY_TO_RELEASE;
            case PUBLISHED -> com.digitilius.editoriallab.entity.ArticleState.PUBLISHED;
            case REJECTED -> com.digitilius.editoriallab.entity.ArticleState.REJECTED;
        };
    }

    @Nullable
    public static com.digitilius.editoriallab.entity.ArticleState stateFromApi(@Nullable String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return stateFromApi(ArticleState.fromValue(value));
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("Unknown article state: " + value, exception);
        }
    }

    @Nullable
    public static com.digitilius.editoriallab.entity.ArticleSource sourceFromApi(@Nullable String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        com.digitilius.editoriallab.entity.ArticleSource source =
                com.digitilius.editoriallab.entity.ArticleSource.fromId(value);
        if (source == null) {
            throw new IllegalArgumentException("Unknown article source: " + value);
        }
        return source;
    }

    @Nullable
    public static ArticleState toApiState(@Nullable com.digitilius.editoriallab.entity.ArticleState state) {
        if (state == null) {
            return null;
        }
        return switch (state) {
            case ASSIGNMENT -> ArticleState.ASSIGNMENT;
            case DRAFT -> ArticleState.DRAFT;
            case REVIEW -> ArticleState.REVIEW;
            case MEANING_CLOSED -> ArticleState.MEANING_CLOSED;
            case READY_TO_RELEASE -> ArticleState.READY_TO_RELEASE;
            case PUBLISHED -> ArticleState.PUBLISHED;
            case REJECTED -> ArticleState.REJECTED;
            case VERIFIED, AGREED, CORRECTED -> throw outOfMvpContract(state);
        };
    }

    private static IllegalStateException outOfMvpContract(com.digitilius.editoriallab.entity.ArticleState state) {
        return new IllegalStateException(
                "Article state %s is outside the MVP API contract".formatted(state.name()));
    }

    @Nullable
    private static ArticleSource toApiSource(@Nullable com.digitilius.editoriallab.entity.ArticleSource source) {
        if (source == null || source.getId() == null) {
            return null;
        }
        return ArticleSource.fromValue(source.getId());
    }

    @Nullable
    private static VersionReason toApiReason(@Nullable com.digitilius.editoriallab.entity.VersionReason reason) {
        if (reason == null || reason.getId() == null) {
            return null;
        }
        return VersionReason.fromValue(reason.getId());
    }

    @Nullable
    private static AuthorKind toApiAuthorKind(@Nullable com.digitilius.editoriallab.entity.AuthorKind authorKind) {
        if (authorKind == null || authorKind.getId() == null) {
            return null;
        }
        return AuthorKind.fromValue(authorKind.getId());
    }

    public OfficeRef toOfficeRef(@Nullable EditorialOffice office) {
        if (office == null) {
            return null;
        }
        OfficeRef ref = new OfficeRef(office.getId(), office.getName());
        ref.setSlug(office.getSlug());
        ref.setWorkMode(WorkMode.fromValue(office.getEffectiveWorkMode().getId()));
        return ref;
    }

    @Nullable
    public MemberRef toMemberRef(@Nullable Membership membership) {
        if (membership == null) {
            return null;
        }
        User user = membership.getUser();
        com.digitilius.editoriallab.entity.MembershipRole role = membership.getRole();
        MemberRef ref = new MemberRef(membership.getId(), fullName(user));
        if (user != null) {
            ref.setUserId(user.getId());
        }
        if (role != null && role.getId() != null) {
            ref.setRole(MembershipRole.fromValue(role.getId()));
        }
        return ref;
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

    private static boolean canEdit(com.digitilius.editoriallab.entity.Article article, UUID currentUserId) {
        Membership assignee = article.getCurrentAssignee();
        if (assignee == null || assignee.getUser() == null
                || !Objects.equals(currentUserId, assignee.getUser().getId())) {
            return false;
        }
        com.digitilius.editoriallab.entity.ArticleState state = article.getState();
        return state == com.digitilius.editoriallab.entity.ArticleState.DRAFT
                || state == com.digitilius.editoriallab.entity.ArticleState.REVIEW;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> parseDocumentMap(@Nullable String json) {
        if (json == null || json.isBlank()) {
            return new HashMap<>();
        }
        try {
            return objectMapper.readValue(json, Map.class);
        } catch (JacksonException exception) {
            throw new IllegalStateException("Stored document is invalid JSON", exception);
        }
    }
}