// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.service;

import com.digitilius.editoriallab.api.dto.ArticleCreateDto;
import com.digitilius.editoriallab.api.dto.ArticleDto;
import com.digitilius.editoriallab.api.dto.ArticlePageDto;
import com.digitilius.editoriallab.api.dto.CommitVersionDto;
import com.digitilius.editoriallab.api.dto.DraftDto;
import com.digitilius.editoriallab.api.dto.DraftPutDto;
import com.digitilius.editoriallab.api.dto.TextVersionDto;
import com.digitilius.editoriallab.api.dto.TextVersionSummaryDto;
import com.digitilius.editoriallab.api.dto.VersionDiffDto;
import com.digitilius.editoriallab.api.error.ApiException;
import com.digitilius.editoriallab.api.error.ErrorCode;
import com.digitilius.editoriallab.api.mapper.ArticleApiMapper;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticleSource;
import com.digitilius.editoriallab.entity.ArticleState;
import com.digitilius.editoriallab.entity.TextVersion;
import com.digitilius.editoriallab.entity.VersionReason;
import com.digitilius.editoriallab.service.ArticleListPage;
import com.digitilius.editoriallab.service.ArticleNotFoundException;
import com.digitilius.editoriallab.service.ArticlePatchCommand;
import com.digitilius.editoriallab.service.ArticleService;
import com.digitilius.editoriallab.service.DraftService;
import com.digitilius.editoriallab.service.DraftState;
import com.digitilius.editoriallab.service.MembershipService;
import com.digitilius.editoriallab.service.VersionNotFoundException;
import com.digitilius.editoriallab.service.VersionService;
import org.springframework.http.HttpStatus;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDate;
import java.util.List;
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

    public ArticlesApiService(ArticleService articleService,
                              DraftService draftService,
                              VersionService versionService,
                              MembershipService membershipService,
                              ArticleApiMapper articleApiMapper,
                              ObjectMapper objectMapper) {
        this.articleService = articleService;
        this.draftService = draftService;
        this.versionService = versionService;
        this.membershipService = membershipService;
        this.articleApiMapper = articleApiMapper;
        this.objectMapper = objectMapper;
    }

    @Transactional(readOnly = true)
    public ArticlePageDto listArticles(UUID userId,
                                       @Nullable UUID officeId,
                                       @Nullable String state,
                                       @Nullable String query,
                                       @Nullable Integer page,
                                       @Nullable Integer size) {
        if (officeId != null) {
            requireOfficeMembership(userId, officeId);
        }
        ArticleState articleState = parseState(state);
        int resolvedPage = page == null ? DEFAULT_PAGE : page;
        int resolvedSize = size == null ? DEFAULT_SIZE : size;
        if (resolvedPage < 0) {
            throw validation("page must be >= 0");
        }
        if (resolvedSize < 1 || resolvedSize > 200) {
            throw validation("size must be between 1 and 200");
        }

        ArticleListPage result = articleService.list(officeId, articleState, query, resolvedPage, resolvedSize);
        return new ArticlePageDto(
                result.items().stream().map(articleApiMapper::toArticleRef).toList(),
                result.total(),
                resolvedPage,
                Math.min(Math.max(resolvedSize, 1), 200));
    }

    @Transactional
    public ArticleDto createArticle(UUID userId, ArticleCreateDto body) {
        validateCreate(body);
        if ("upload".equals(body.source()) || body.importId() != null) {
            throw new ApiException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    ErrorCode.VALIDATION,
                    "File upload and importId are not supported until step 1.6; use source paste or writer");
        }
        ArticleSource source = ArticleApiMapper.sourceFromApi(body.source());
        Article article = articleService.create(
                body.office(),
                body.title().trim(),
                source,
                body.requirementsText(),
                body.deadline(),
                body.text());
        return articleApiMapper.toArticleDto(article, userId);
    }

    @Transactional(readOnly = true)
    public ArticleDto getArticle(UUID userId, UUID articleId) {
        Article article = articleService.get(articleId)
                .orElseThrow(() -> new ArticleNotFoundException(articleId));
        return articleApiMapper.toArticleDto(article, userId);
    }

    @Transactional
    public ArticleDto patchArticle(UUID userId, UUID articleId, JsonNode body) {
        ArticlePatchCommand command = parsePatch(body);
        Article article = articleService.patch(articleId, command);
        return articleApiMapper.toArticleDto(article, userId);
    }

    @Transactional(readOnly = true)
    public DraftDto getDraft(UUID userId, UUID articleId) {
        ensureArticleVisible(articleId);
        DraftState state = draftService.get(articleId)
                .orElseThrow(() -> new ArticleNotFoundException(articleId));
        return articleApiMapper.toDraftDto(articleId, state);
    }

    @Transactional
    public DraftDto putDraft(UUID userId, UUID articleId, DraftPutDto body) {
        validateDraftPut(body);
        ensureArticleVisible(articleId);
        String documentJson = documentJson(body.doc());
        DraftState state = draftService.save(articleId, body.revision(), documentJson);
        return articleApiMapper.toDraftDto(articleId, state);
    }

    @Transactional
    public TextVersionSummaryDto commitVersion(UUID userId, UUID articleId, @Nullable CommitVersionDto body) {
        ensureArticleVisible(articleId);
        String comment = body == null ? null : body.comment();
        TextVersion version = versionService.commit(
                articleId, VersionReason.MANUAL, null, null, comment);
        return articleApiMapper.toVersionSummary(version);
    }

    @Transactional(readOnly = true)
    public List<TextVersionSummaryDto> listVersions(UUID userId, UUID articleId) {
        ensureArticleVisible(articleId);
        return versionService.list(articleId).stream()
                .map(articleApiMapper::toVersionSummary)
                .toList();
    }

    @Transactional(readOnly = true)
    public TextVersionDto getVersion(UUID userId, UUID versionId) {
        TextVersion version = versionService.get(versionId)
                .orElseThrow(() -> new VersionNotFoundException(versionId));
        return articleApiMapper.toVersionDto(version);
    }

    @Transactional(readOnly = true)
    public VersionDiffDto diffVersions(UUID userId, UUID fromId, UUID toId) {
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

    @Nullable
    private ArticleState parseState(@Nullable String state) {
        if (state == null || state.isBlank()) {
            return null;
        }
        try {
            return ArticleApiMapper.stateFromApi(state);
        } catch (IllegalArgumentException exception) {
            throw validation(exception.getMessage());
        }
    }

    private static void validateCreate(ArticleCreateDto body) {
        if (body == null) {
            throw validation("Request body is required");
        }
        if (body.office() == null) {
            throw validation("office is required");
        }
        if (body.title() == null || body.title().isBlank()) {
            throw validation("title is required");
        }
        if (body.source() == null || body.source().isBlank()) {
            throw validation("source is required");
        }
    }

    private static void validateDraftPut(DraftPutDto body) {
        if (body == null || body.doc() == null) {
            throw validation("doc is required");
        }
    }

    private ArticlePatchCommand parsePatch(JsonNode body) {
        if (body == null || !body.isObject()) {
            throw validation("Request body must be a JSON object");
        }
        Optional<String> title = Optional.empty();
        if (body.has("title")) {
            JsonNode node = body.get("title");
            if (!node.isNull() && node.asText().isBlank()) {
                throw validation("title must not be blank");
            }
            title = Optional.ofNullable(node.isNull() ? null : node.asText());
        }
        Optional<String> requirements = Optional.empty();
        if (body.has("requirementsText")) {
            JsonNode node = body.get("requirementsText");
            requirements = Optional.of(node.isNull() ? null : node.asText());
        }
        boolean clearDeadline = body.has("deadline") && body.get("deadline").isNull();
        Optional<LocalDate> deadline = Optional.empty();
        if (body.has("deadline") && !body.get("deadline").isNull()) {
            try {
                deadline = Optional.of(LocalDate.parse(body.get("deadline").asText()));
            } catch (RuntimeException exception) {
                throw validation("deadline must be an ISO date");
            }
        }
        return new ArticlePatchCommand(title, requirements, deadline, clearDeadline);
    }

    private String documentJson(JsonNode doc) {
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