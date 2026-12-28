// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.service;

import com.digitilius.editoriallab.api.error.ApiException;
import com.digitilius.editoriallab.api.error.ErrorCode;
import com.digitilius.editoriallab.api.generated.model.Article;
import com.digitilius.editoriallab.api.generated.model.ArticleCreate;
import com.digitilius.editoriallab.api.generated.model.ArticlePage;
import com.digitilius.editoriallab.api.generated.model.ArticlePatch;
import com.digitilius.editoriallab.api.generated.model.ArticleState;
import com.digitilius.editoriallab.api.generated.model.CommitVersionRequest;
import com.digitilius.editoriallab.api.generated.model.Draft;
import com.digitilius.editoriallab.api.generated.model.DraftPut;
import com.digitilius.editoriallab.api.generated.model.TextVersion;
import com.digitilius.editoriallab.api.generated.model.TextVersionSummary;
import com.digitilius.editoriallab.api.generated.model.VersionDiff;
import com.digitilius.editoriallab.api.mapper.ArticleApiMapper;
import com.digitilius.editoriallab.conversion.PandocException;
import com.digitilius.editoriallab.entity.ArticleSource;
import com.digitilius.editoriallab.service.ArticleListPage;
import com.digitilius.editoriallab.service.ArticleNotFoundException;
import com.digitilius.editoriallab.service.ArticlePatchCommand;
import com.digitilius.editoriallab.service.ArticleService;
import com.digitilius.editoriallab.service.DraftService;
import com.digitilius.editoriallab.service.ImportService;
import com.digitilius.editoriallab.service.PasteFormat;
import com.digitilius.editoriallab.service.DraftState;
import com.digitilius.editoriallab.service.MembershipService;
import com.digitilius.editoriallab.service.OnboardingDemoChecksService;
import com.digitilius.editoriallab.service.VersionNotFoundException;
import com.digitilius.editoriallab.service.VersionService;
import org.openapitools.jackson.nullable.JsonNullable;
import org.springframework.http.HttpStatus;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service("editlab_ArticlesApiService")
public class ArticlesApiService {

    private static final int DEFAULT_PAGE = 0;
    private static final int DEFAULT_SIZE = 50;

    private final ArticleService articleService;
    private final DraftService draftService;
    private final VersionService versionService;
    private final MembershipService membershipService;
    private final ArticleApiMapper articleApiMapper;
    private final ObjectMapper objectMapper;
    private final ImportService importService;
    private final OnboardingDemoChecksService onboardingDemoChecksService;

    public ArticlesApiService(ArticleService articleService,
                              DraftService draftService,
                              VersionService versionService,
                              MembershipService membershipService,
                              ArticleApiMapper articleApiMapper,
                              ObjectMapper objectMapper,
                              ImportService importService,
                              OnboardingDemoChecksService onboardingDemoChecksService) {
        this.articleService = articleService;
        this.draftService = draftService;
        this.versionService = versionService;
        this.membershipService = membershipService;
        this.articleApiMapper = articleApiMapper;
        this.objectMapper = objectMapper;
        this.importService = importService;
        this.onboardingDemoChecksService = onboardingDemoChecksService;
    }

    @Transactional(readOnly = true)
    public ArticlePage listArticles(UUID userId,
                                    @Nullable UUID officeId,
                                    @Nullable ArticleState state,
                                    @Nullable String query,
                                    @Nullable Integer page,
                                    @Nullable Integer size) {
        if (officeId != null) {
            requireOfficeMembership(userId, officeId);
        }
        com.digitilius.editoriallab.entity.ArticleState articleState = ArticleApiMapper.stateFromApi(state);
        int resolvedPage = page == null ? DEFAULT_PAGE : page;
        int resolvedSize = size == null ? DEFAULT_SIZE : size;
        if (resolvedPage < 0) {
            throw validation("page must be >= 0");
        }
        if (resolvedSize < 1 || resolvedSize > 200) {
            throw validation("size must be between 1 and 200");
        }

        ArticleListPage result = articleService.list(officeId, articleState, query, resolvedPage, resolvedSize);
        ArticlePage pageModel = new ArticlePage(
                result.items().stream().map(articleApiMapper::toArticleRef).toList(),
                Math.toIntExact(result.total()));
        pageModel.setPage(resolvedPage);
        pageModel.setSize(Math.min(Math.max(resolvedSize, 1), 200));
        return pageModel;
    }

    @Transactional
    public Article createArticle(UUID userId, ArticleCreate body) {
        validateCreate(body);
        if (body.getSource() == ArticleCreate.SourceEnum.UPLOAD) {
            if (body.getImportId() == null) {
                throw validation("importId is required for source upload");
            }
            return articleApiMapper.toArticle(importService.createArticle(
                    body.getOffice(),
                    body.getTitle().trim(),
                    body.getRequirementsText(),
                    body.getDeadline(),
                    body.getImportId()), userId);
        }
        if (body.getImportId() != null) {
            throw validation("importId is allowed only for source upload");
        }
        ArticleSource source = ArticleApiMapper.sourceFromApi(body.getSource().getValue());
        PasteFormat format = body.getTextFormat() == ArticleCreate.TextFormatEnum.MARKDOWN
                ? PasteFormat.MARKDOWN
                : PasteFormat.PLAIN;
        com.digitilius.editoriallab.entity.Article article;
        try {
            article = articleService.create(
                    body.getOffice(),
                    body.getTitle().trim(),
                    source,
                    body.getRequirementsText(),
                    body.getDeadline(),
                    body.getText(),
                    format);
        } catch (PandocException exception) {
            if (exception.getReason() == PandocException.Reason.NOT_AVAILABLE
                    || exception.getReason() == PandocException.Reason.FAILED) {
                throw exception;
            }
            throw validation("Markdown text cannot be converted: " + exception.getMessage());
        }
        return articleApiMapper.toArticle(article, userId);
    }

    @Transactional
    public Article getArticle(UUID userId, UUID articleId) {
        com.digitilius.editoriallab.entity.Article article = articleService.get(articleId)
                .orElseThrow(() -> new ArticleNotFoundException(articleId));
        UUID membershipId = membershipService.findMembershipId(userId, article.getOffice().getId()).orElse(null);
        onboardingDemoChecksService.ensureDemoArticleChecks(articleId, membershipId);
        return articleApiMapper.toArticle(article, userId);
    }

    @Transactional
    public Article patchArticle(UUID userId, UUID articleId, ArticlePatch body) {
        ArticlePatchCommand command = parsePatch(body);
        com.digitilius.editoriallab.entity.Article article = articleService.patch(articleId, command);
        return articleApiMapper.toArticle(article, userId);
    }

    @Transactional(readOnly = true)
    public Draft getDraft(UUID userId, UUID articleId) {
        ensureArticleVisible(articleId);
        DraftState state = draftService.get(articleId)
                .orElseThrow(() -> new ArticleNotFoundException(articleId));
        return articleApiMapper.toDraft(articleId, state);
    }

    @Transactional
    public Draft putDraft(UUID userId, UUID articleId, DraftPut body) {
        validateDraftPut(body);
        ensureArticleVisible(articleId);
        String documentJson = documentJson(body.getDoc());
        DraftState state = draftService.save(articleId, body.getRevision(), documentJson);
        return articleApiMapper.toDraft(articleId, state);
    }

    @Transactional
    public TextVersionSummary commitVersion(UUID userId, UUID articleId, CommitVersionRequest body) {
        ensureArticleVisible(articleId);
        String comment = body == null ? null : body.getComment();
        com.digitilius.editoriallab.entity.TextVersion version = versionService.commit(
                articleId,
                com.digitilius.editoriallab.entity.VersionReason.MANUAL,
                null,
                null,
                comment);
        return articleApiMapper.toVersionSummary(version);
    }

    @Transactional(readOnly = true)
    public List<TextVersionSummary> listVersions(UUID userId, UUID articleId) {
        ensureArticleVisible(articleId);
        return versionService.list(articleId).stream()
                .map(articleApiMapper::toVersionSummary)
                .toList();
    }

    @Transactional(readOnly = true)
    public TextVersion getVersion(UUID userId, UUID versionId) {
        com.digitilius.editoriallab.entity.TextVersion version = versionService.get(versionId)
                .orElseThrow(() -> new VersionNotFoundException(versionId));
        return articleApiMapper.toVersion(version);
    }

    @Transactional(readOnly = true)
    public VersionDiff diffVersions(UUID userId, UUID fromId, UUID toId) {
        return articleApiMapper.toVersionDiff(versionService.diff(fromId, toId));
    }

    private void ensureArticleVisible(UUID articleId) {
        articleService.get(articleId).orElseThrow(() -> new ArticleNotFoundException(articleId));
    }

    private void requireOfficeMembership(UUID userId, UUID officeId) {
        if (membershipService.findRole(userId, officeId).isEmpty()) {
            throw new ApiException(HttpStatus.FORBIDDEN, ErrorCode.NO_MEMBERSHIP,
                    "User is not an active member of the office");
        }
    }

    private static void validateCreate(ArticleCreate body) {
        if (body == null) {
            throw validation("Request body is required");
        }
        if (body.getOffice() == null) {
            throw validation("office is required");
        }
        if (body.getTitle() == null || body.getTitle().isBlank()) {
            throw validation("title is required");
        }
        if (body.getSource() == null) {
            throw validation("source is required");
        }
    }

    private static void validateDraftPut(DraftPut body) {
        if (body == null || body.getDoc() == null) {
            throw validation("doc is required");
        }
    }

    private ArticlePatchCommand parsePatch(ArticlePatch patch) {
        if (patch == null) {
            throw validation("Request body is required");
        }
        Optional<String> title = Optional.empty();
        if (patch.getTitle() != null) {
            if (patch.getTitle().isBlank()) {
                throw validation("title must not be blank");
            }
            title = Optional.of(patch.getTitle());
        }
        Optional<String> requirements = Optional.empty();
        JsonNullable<String> requirementsText = patch.getRequirementsText();
        if (requirementsText != null && requirementsText.isPresent()) {
            requirements = Optional.ofNullable(requirementsText.get());
        }
        boolean clearDeadline = false;
        Optional<LocalDate> deadline = Optional.empty();
        JsonNullable<LocalDate> deadlineNullable = patch.getDeadline();
        if (deadlineNullable != null && deadlineNullable.isPresent()) {
            LocalDate value = deadlineNullable.get();
            if (value == null) {
                clearDeadline = true;
            } else {
                deadline = Optional.of(value);
            }
        }
        return new ArticlePatchCommand(title, requirements, deadline, clearDeadline);
    }

    private String documentJson(Map<String, Object> doc) {
        try {
            return objectMapper.writeValueAsString(doc);
        } catch (Exception exception) {
            throw validation("doc must be a JSON object");
        }
    }

    private static ApiException validation(String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.VALIDATION, message);
    }
}