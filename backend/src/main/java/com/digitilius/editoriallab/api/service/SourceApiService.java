// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.service;

import com.digitilius.editoriallab.api.error.ApiException;
import com.digitilius.editoriallab.api.error.ErrorCode;
import com.digitilius.editoriallab.api.generated.model.SourceDocumentCreate;
import com.digitilius.editoriallab.api.mapper.SourceApiMapper;
import com.digitilius.editoriallab.conversion.PandocException;
import com.digitilius.editoriallab.conversion.PandocProperties;
import com.digitilius.editoriallab.conversion.SourceFileTextExtractor;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.EventType;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.SourceDocument;
import com.digitilius.editoriallab.entity.SourceDocumentKind;
import com.digitilius.editoriallab.files.ContentStorage;
import com.digitilius.editoriallab.service.ArticleNotFoundException;
import com.digitilius.editoriallab.service.ArticleService;
import com.digitilius.editoriallab.service.EventLog;
import com.digitilius.editoriallab.service.MembershipService;
import com.digitilius.editoriallab.sources.url.SourcesUrlProperties;
import com.digitilius.editoriallab.sources.url.UrlFetchFailureReason;
import com.digitilius.editoriallab.sources.url.UrlSourceTextExtractor;
import com.digitilius.editoriallab.sources.url.UrlSourceValidator;
import io.jmix.core.DataManager;
import io.jmix.core.FetchPlan;
import io.jmix.core.FetchPlans;
import io.jmix.core.FileRef;
import io.jmix.core.TimeSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service("editlab_SourceApiService")
public class SourceApiService {

    private static final Logger log = LoggerFactory.getLogger(SourceApiService.class);

    static final int TEXT_MAX_LENGTH = 512_000;
    private static final int TITLE_MAX_LENGTH = 255;

    private final ArticleService articleService;
    private final DataManager dataManager;
    private final MembershipService membershipService;
    private final SourceApiMapper sourceApiMapper;
    private final EventLog eventLog;
    private final TimeSource timeSource;
    private final FetchPlan sourceFetchPlan;
    private final ContentStorage contentStorage;
    private final SourceFileTextExtractor sourceFileTextExtractor;
    private final PandocProperties pandocProperties;
    private final TransactionTemplate transactionTemplate;
    private final SourcesUrlProperties sourcesUrlProperties;
    private final UrlSourceTextExtractor urlSourceTextExtractor;

    public SourceApiService(
            ArticleService articleService,
            DataManager dataManager,
            MembershipService membershipService,
            SourceApiMapper sourceApiMapper,
            EventLog eventLog,
            TimeSource timeSource,
            FetchPlans fetchPlans,
            ContentStorage contentStorage,
            SourceFileTextExtractor sourceFileTextExtractor,
            PandocProperties pandocProperties,
            PlatformTransactionManager transactionManager,
            SourcesUrlProperties sourcesUrlProperties,
            UrlSourceTextExtractor urlSourceTextExtractor) {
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
        this.contentStorage = contentStorage;
        this.sourceFileTextExtractor = sourceFileTextExtractor;
        this.pandocProperties = pandocProperties;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.sourcesUrlProperties = sourcesUrlProperties;
        this.urlSourceTextExtractor = urlSourceTextExtractor;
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

    public com.digitilius.editoriallab.api.generated.model.SourceDocument addSource(
            UUID userId, UUID articleId, SourceDocumentCreate body) {
        SourceDocumentKind kind = resolveKind(body);
        if (kind == SourceDocumentKind.URL) {
            return addUrlSource(userId, articleId, body);
        }
        return transactionTemplate.execute(status -> {
            Article article = ensureArticleVisible(articleId);
            EditorialOffice office = article.getOffice();
            Membership addedBy = membershipService.findActiveMembership(userId, office.getId())
                    .orElseThrow(() -> new ArticleNotFoundException(articleId));
            String text = normalizeText(body, kind);
            String title = resolveTitle(body, text);
            return persistNewSource(article, office, addedBy, kind, title, text, null);
        });
    }

    @Transactional
    public com.digitilius.editoriallab.api.generated.model.SourceDocument addSourceFromFile(
            UUID userId, UUID articleId, MultipartFile file, @Nullable String title) {
        Article article = ensureArticleVisible(articleId);
        EditorialOffice office = article.getOffice();
        Membership addedBy = membershipService.findActiveMembership(userId, office.getId())
                .orElseThrow(() -> new ArticleNotFoundException(articleId));

        if (file == null || file.isEmpty()) {
            throw validation("file has no extractable text");
        }
        long maxBytes = pandocProperties.getMaxInputSize().toBytes();
        if (file.getSize() > maxBytes) {
            throw validation("File is larger than " + pandocProperties.getMaxInputSize().toMegabytes() + " MB");
        }
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException exception) {
            throw validation("file cannot be read");
        }
        SourceFileTextExtractor.ExtractionResult extracted;
        try {
            extracted = sourceFileTextExtractor.extract(bytes, file.getOriginalFilename());
        } catch (IllegalArgumentException exception) {
            throw validation(exception.getMessage());
        } catch (PandocException exception) {
            handlePandocException(exception);
            throw new IllegalStateException("unreachable");
        }
        String text = extracted.text();
        if (text.length() > TEXT_MAX_LENGTH) {
            throw validation("text is too long");
        }
        String resolvedTitle = resolveFileTitle(title, file.getOriginalFilename(), text);

        SourceDocument source = dataManager.create(SourceDocument.class);
        source.setArticle(article);
        source.setOffice(office);
        source.setKind(SourceDocumentKind.FILE);
        source.setTitle(resolvedTitle);
        source.setText(text);
        source.setUrl(null);
        source.setAddedBy(addedBy);
        source.setAddedAt(timeSource.now().toOffsetDateTime());

        String key = ContentStorage.sourceKey(
                office.getId(), articleId, source.getId(), extracted.storageExtension());
        FileRef stored = contentStorage.store(key, new ByteArrayInputStream(bytes));
        source.setFile(stored);
        try {
            SourceDocument saved = dataManager.save(source);
            appendSourcesChangedEvent(office, article);
            return sourceApiMapper.toSourceDocument(reload(saved.getId()));
        } catch (RuntimeException exception) {
            contentStorage.delete(stored);
            throw exception;
        }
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
        FileRef file = source.getKind() == SourceDocumentKind.FILE ? source.getFile() : null;
        dataManager.remove(source);
        appendSourcesChangedEvent(office, article);
        if (file != null) {
            deleteStoredFileAfterCommit(file);
        }
    }

    private void handlePandocException(PandocException exception) {
        if (exception.getReason() == PandocException.Reason.NOT_AVAILABLE) {
            throw exception;
        }
        if (exception.getReason() == PandocException.Reason.INPUT_TOO_LARGE
                || exception.getReason() == PandocException.Reason.OUTPUT_TOO_LARGE) {
            throw validation("File is larger than " + pandocProperties.getMaxInputSize().toMegabytes() + " MB");
        }
        throw validation("File could not be converted");
    }

    private void deleteStoredFileAfterCommit(FileRef file) {
        Runnable delete = () -> {
            try {
                contentStorage.delete(file);
            } catch (RuntimeException exception) {
                log.warn("Failed to delete source file {}: {}", file, exception.getMessage());
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    delete.run();
                }
            });
        } else {
            delete.run();
        }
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
            return SourceDocumentKind.URL;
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

    private static String resolveFileTitle(
            @Nullable String titleParam, @Nullable String originalFilename, String text) {
        if (titleParam != null) {
            String title = titleParam.strip();
            if (title.isEmpty()) {
                throw validation("title is required");
            }
            if (title.length() > TITLE_MAX_LENGTH) {
                throw validation("title is too long");
            }
            return title;
        }
        String fromFilename = basenameWithoutExtension(originalFilename);
        if (fromFilename != null) {
            fromFilename = fromFilename.strip();
            if (!fromFilename.isEmpty()) {
                return truncateTitle(fromFilename);
            }
        }
        String derived = deriveTitleFromText(text);
        if (derived.isEmpty()) {
            throw validation("title is required");
        }
        return derived;
    }

    @Nullable
    private static String basenameWithoutExtension(@Nullable String filename) {
        if (filename == null || filename.isBlank()) {
            return null;
        }
        String name = filename;
        int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        if (slash >= 0) {
            name = name.substring(slash + 1);
        }
        int dot = name.lastIndexOf('.');
        if (dot <= 0) {
            return dot == 0 ? "" : name;
        }
        return name.substring(0, dot);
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

    private com.digitilius.editoriallab.api.generated.model.SourceDocument addUrlSource(
            UUID userId, UUID articleId, SourceDocumentCreate body) {
        // Access check in a short read-only transaction; the network fetch runs with no open transaction.
        transactionTemplate.executeWithoutResult(status -> {
            Article article = ensureArticleVisible(articleId);
            membershipService.findActiveMembership(userId, article.getOffice().getId())
                    .orElseThrow(() -> new ArticleNotFoundException(articleId));
        });
        if (!sourcesUrlProperties.isEnabled()) {
            throw validation("URL sources are disabled");
        }
        String url = UrlSourceValidator.validateAndNormalize(body.getUrl() == null ? null : body.getUrl().toString());
        URI uri = URI.create(url);
        UrlSourceTextExtractor.Outcome outcome = urlSourceTextExtractor.extract(url);
        boolean fetchFailed = outcome.failureReason() != null;
        String title = resolveUrlTitle(body, outcome.pageTitle(), uri, fetchFailed);
        String text = fetchFailed ? "" : truncateSourceText(outcome.text());
        if (fetchFailed) {
            UrlFetchFailureReason reason = outcome.failureReason();
            log.warn(
                    "URL source fetch failed: reason={} host={}",
                    reason != null ? reason.name() : "UNKNOWN",
                    UrlSourceValidator.displayHost(uri));
        }
        return transactionTemplate.execute(status -> {
            Article article = ensureArticleVisible(articleId);
            EditorialOffice office = article.getOffice();
            Membership addedBy = membershipService.findActiveMembership(userId, office.getId())
                    .orElseThrow(() -> new ArticleNotFoundException(articleId));
            return persistNewSource(article, office, addedBy, SourceDocumentKind.URL, title, text, url);
        });
    }

    private com.digitilius.editoriallab.api.generated.model.SourceDocument persistNewSource(
            Article article,
            EditorialOffice office,
            Membership addedBy,
            SourceDocumentKind kind,
            String title,
            String text,
            @Nullable String url) {
        SourceDocument source = dataManager.create(SourceDocument.class);
        source.setArticle(article);
        source.setOffice(office);
        source.setKind(kind);
        source.setTitle(title);
        source.setText(text);
        source.setUrl(url);
        source.setFile(null);
        source.setAddedBy(addedBy);
        source.setAddedAt(timeSource.now().toOffsetDateTime());
        SourceDocument saved = dataManager.save(source);
        appendSourcesChangedEvent(office, article);
        return sourceApiMapper.toSourceDocument(reload(saved.getId()));
    }

    private static String resolveUrlTitle(
            SourceDocumentCreate body, @Nullable String pageTitle, URI uri, boolean fetchFailed) {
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
        if (!fetchFailed) {
            if (pageTitle != null && !pageTitle.isBlank()) {
                return truncateTitle(pageTitle.strip());
            }
        }
        return truncateTitle(UrlSourceValidator.displayHost(uri));
    }

    private static String truncateSourceText(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        if (text.length() <= TEXT_MAX_LENGTH) {
            return text;
        }
        int end = TEXT_MAX_LENGTH;
        if (Character.isHighSurrogate(text.charAt(end - 1))) {
            end--;
        }
        return text.substring(0, end);
    }

    private static ApiException validation(String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.VALIDATION, message);
    }

    private static ApiException sourceNotFound() {
        return new ApiException(HttpStatus.NOT_FOUND, ErrorCode.NOT_FOUND, "Source not found");
    }
}