// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.service;

import com.digitilius.editoriallab.api.error.ApiException;
import com.digitilius.editoriallab.api.error.ErrorCode;
import com.digitilius.editoriallab.api.generated.model.SourceDocumentCreate;
import com.digitilius.editoriallab.api.mapper.SourceApiMapper;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.EventType;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.SourceDocument;
import com.digitilius.editoriallab.entity.SourceDocumentKind;
import com.digitilius.editoriallab.service.ArticleNotFoundException;
import com.digitilius.editoriallab.service.ArticleService;
import com.digitilius.editoriallab.service.EventLog;
import com.digitilius.editoriallab.service.MembershipService;
import io.jmix.core.DataManager;
import io.jmix.core.FetchPlan;
import io.jmix.core.FetchPlans;
import io.jmix.core.TimeSource;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service("editlab_SourceApiService")
public class SourceApiService {

    static final int TEXT_MAX_LENGTH = 512_000;
    private static final int TITLE_MAX_LENGTH = 255;

    private final ArticleService articleService;
    private final DataManager dataManager;
    private final MembershipService membershipService;
    private final SourceApiMapper sourceApiMapper;
    private final EventLog eventLog;
    private final TimeSource timeSource;
    private final FetchPlan sourceFetchPlan;

    public SourceApiService(
            ArticleService articleService,
            DataManager dataManager,
            MembershipService membershipService,
            SourceApiMapper sourceApiMapper,
            EventLog eventLog,
            TimeSource timeSource,
            FetchPlans fetchPlans) {
        this.articleService = articleService;
        this.dataManager = dataManager;
        this.membershipService = membershipService;
        this.sourceApiMapper = sourceApiMapper;
        this.eventLog = eventLog;
        this.timeSource = timeSource;
        this.sourceFetchPlan = fetchPlans.builder(SourceDocument.class)
                .addFetchPlan(FetchPlan.BASE)
                .add("addedBy", addedBy -> addedBy
                        .addFetchPlan(FetchPlan.BASE)
                        .add("user", user -> user.addFetchPlan(FetchPlan.BASE)))
                .build();
    }

    @Transactional(readOnly = true)
    public List<com.digitilius.editoriallab.api.generated.model.SourceDocument> listSources(
            UUID userId, UUID articleId) {
        ensureArticleVisible(articleId);
        List<SourceDocument> rows = dataManager.load(SourceDocument.class)
                .query("select s from editlab_SourceDocument s where s.article.id = :articleId "
                        + "order by s.addedAt asc, s.id asc")
                .parameter("articleId", articleId)
                .fetchPlan(sourceFetchPlan)
                .list();
        return rows.stream().map(sourceApiMapper::toSourceDocument).toList();
    }

    @Transactional
    public com.digitilius.editoriallab.api.generated.model.SourceDocument addSource(
            UUID userId, UUID articleId, SourceDocumentCreate body) {
        Article article = ensureArticleVisible(articleId);
        EditorialOffice office = article.getOffice();
        Membership addedBy = membershipService.findActiveMembership(userId, office.getId())
                .orElseThrow(() -> new ArticleNotFoundException(articleId));

        SourceDocumentKind kind = resolveKind(body);
        String text = normalizeText(body, kind);
        String title = resolveTitle(body, text);

        SourceDocument source = dataManager.create(SourceDocument.class);
        source.setArticle(article);
        source.setOffice(office);
        source.setKind(kind);
        source.setTitle(title);
        source.setText(text);
        source.setUrl(null);
        source.setFile(null);
        source.setAddedBy(addedBy);
        source.setAddedAt(timeSource.now().toOffsetDateTime());
        SourceDocument saved = dataManager.save(source);

        appendSourcesChangedEvent(office, article);

        return sourceApiMapper.toSourceDocument(reload(saved.getId()));
    }

    @Transactional
    public void deleteSource(UUID userId, UUID sourceId) {
        SourceDocument source = dataManager.load(SourceDocument.class)
                .id(sourceId)
                .fetchPlan(fetch -> fetch.addFetchPlan(FetchPlan.BASE)
                        .add("article", article -> article.addFetchPlan(FetchPlan.BASE))
                        .add("office", office -> office.addFetchPlan(FetchPlan.BASE)))
                .optional()
                .orElseThrow(() -> sourceNotFound());
        Article article = source.getArticle();
        if (article == null) {
            throw sourceNotFound();
        }
        ensureArticleVisible(article.getId());
        EditorialOffice office = source.getOffice();
        dataManager.remove(source);
        appendSourcesChangedEvent(office, article);
    }

    private SourceDocument reload(UUID sourceId) {
        return dataManager.load(SourceDocument.class)
                .id(sourceId)
                .fetchPlan(sourceFetchPlan)
                .one();
    }

    private void appendSourcesChangedEvent(EditorialOffice office, Article article) {
        eventLog.append(
                EventType.ARTICLE_CHANGED,
                office,
                article,
                eventLog.resolveActor(office.getId()),
                null,
                null,
                Map.of("fields", List.of("sources")));
    }

    private Article ensureArticleVisible(UUID articleId) {
        return articleService.get(articleId)
                .orElseThrow(() -> new ArticleNotFoundException(articleId));
    }

    private static SourceDocumentKind resolveKind(SourceDocumentCreate body) {
        SourceDocumentCreate.KindEnum apiKind = body.getKind();
        if (apiKind == null) {
            throw validation("kind is required");
        }
        if (apiKind == SourceDocumentCreate.KindEnum.URL) {
            throw validation("URL sources are not supported yet");
        }
        if (apiKind == SourceDocumentCreate.KindEnum.NOTE) {
            return SourceDocumentKind.NOTE;
        }
        if (apiKind == SourceDocumentCreate.KindEnum.TRANSCRIPT) {
            return SourceDocumentKind.TRANSCRIPT;
        }
        throw validation("unsupported source kind");
    }

    private static String normalizeText(SourceDocumentCreate body, SourceDocumentKind kind) {
        if (kind != SourceDocumentKind.NOTE && kind != SourceDocumentKind.TRANSCRIPT) {
            return null;
        }
        String text = body.getText();
        if (text == null || text.isBlank()) {
            throw validation("text is required");
        }
        text = text.strip();
        if (text.length() > TEXT_MAX_LENGTH) {
            throw validation("text is too long");
        }
        return text;
    }

    private static String resolveTitle(SourceDocumentCreate body, String text) {
        String title = body.getTitle();
        if (title != null && !title.isBlank()) {
            title = title.strip();
            if (title.isEmpty()) {
                throw validation("title is required");
            }
            if (title.length() > TITLE_MAX_LENGTH) {
                throw validation("title is too long");
            }
            return title;
        }
        title = deriveTitleFromText(text);
        if (title.isEmpty()) {
            throw validation("title is required");
        }
        return title;
    }

    private static String deriveTitleFromText(String text) {
        return Arrays.stream(text.split("\\R"))
                .map(String::strip)
                .filter(line -> !line.isEmpty())
                .findFirst()
                .map(line -> truncateTitle(line))
                .orElse("");
    }

    private static String truncateTitle(String title) {
        if (title.length() <= TITLE_MAX_LENGTH) {
            return title;
        }
        int end = TITLE_MAX_LENGTH;
        if (Character.isHighSurrogate(title.charAt(end - 1))) {
            end--;
        }
        return title.substring(0, end);
    }

    private static ApiException validation(String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.VALIDATION, message);
    }

    private static ApiException sourceNotFound() {
        return new ApiException(HttpStatus.NOT_FOUND, ErrorCode.NOT_FOUND, "Source not found");
    }
}