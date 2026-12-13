// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.security.CurrentUserService;
import com.digitilius.editoriallab.security.NotOfficeMemberException;
import com.digitilius.editoriallab.conversion.MarkdownPasteConverter;
import com.digitilius.editoriallab.document.DocumentProcessor;
import com.digitilius.editoriallab.document.NormalizedDocument;
import com.digitilius.editoriallab.document.PastePlainTextConverter;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticleSource;
import com.digitilius.editoriallab.entity.ArticleState;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.EventType;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.process.ArticleProcessStarter;
import io.jmix.core.DataManager;
import io.jmix.core.Sort;
import org.springframework.lang.Nullable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Service("editlab_ArticleService")
public class ArticleService {

    private static final int MAX_PAGE_SIZE = 200;

    private final DataManager dataManager;
    private final CurrentUserService currentUserService;
    private final MembershipService membershipService;
    private final DocumentProcessor documentProcessor;
    private final ObjectMapper objectMapper;
    private final EventLog eventLog;
    private final MarkdownPasteConverter markdownPasteConverter;
    private final ArticleProcessStarter articleProcessStarter;

    public ArticleService(DataManager dataManager,
                          CurrentUserService currentUserService,
                          MembershipService membershipService,
                          DocumentProcessor documentProcessor,
                          ObjectMapper objectMapper,
                          EventLog eventLog,
                          MarkdownPasteConverter markdownPasteConverter,
                          ArticleProcessStarter articleProcessStarter) {
        this.dataManager = dataManager;
        this.currentUserService = currentUserService;
        this.membershipService = membershipService;
        this.documentProcessor = documentProcessor;
        this.objectMapper = objectMapper;
        this.eventLog = eventLog;
        this.markdownPasteConverter = markdownPasteConverter;
        this.articleProcessStarter = articleProcessStarter;
    }

    /**
     * Creates a draft article in the given office for the current user. Initial {@code workingDraftDirty}
     * is {@code true} when the initial document has text (paste with content); empty paste and writer
     * start with {@code false} because nothing is pending commit yet.
     */
    @Transactional
    public Article create(UUID officeId,
                          String title,
                          ArticleSource source,
                          @Nullable String requirementsText,
                          @Nullable LocalDate deadline,
                          @Nullable String text) {
        return create(officeId, title, source, requirementsText, deadline, text, PasteFormat.PLAIN);
    }

    /**
     * Same as {@link #create(UUID, String, ArticleSource, String, LocalDate, String)}; for {@code paste} the
     * text is read as {@code format} (markdown is converted with the file import mapping).
     */
    @Transactional
    public Article create(UUID officeId,
                          String title,
                          ArticleSource source,
                          @Nullable String requirementsText,
                          @Nullable LocalDate deadline,
                          @Nullable String text,
                          PasteFormat format) {
        UUID userId = currentUserService.requireUserId();
        Membership membership = membershipService.findActiveMembership(userId, officeId)
                .orElseThrow(NotOfficeMemberException::new);

        if (source == ArticleSource.UPLOAD) {
            throw new IllegalArgumentException(
                    "Article source upload is not supported until step 1.6 (importId)");
        }

        String rawDocumentJson = initialDocumentJson(source, text, format);
        return persist(membership, officeId, title, source, requirementsText, deadline, rawDocumentJson,
                source == ArticleSource.PASTE, Map.of("source", source.getId()));
    }

    /**
     * Creates a draft article with source {@code upload} from a converted document (step 1.6.6); the
     * caller links the import and moves its images.
     */
    @Transactional
    public Article createFromImport(UUID officeId,
                                    String title,
                                    @Nullable String requirementsText,
                                    @Nullable LocalDate deadline,
                                    String documentJson,
                                    UUID importId) {
        UUID userId = currentUserService.requireUserId();
        Membership membership = membershipService.findActiveMembership(userId, officeId)
                .orElseThrow(NotOfficeMemberException::new);
        return persist(membership, officeId, title, ArticleSource.UPLOAD, requirementsText, deadline, documentJson,
                true, Map.of("source", ArticleSource.UPLOAD.getId(), "importId", importId.toString()));
    }

    private Article persist(Membership membership,
                            UUID officeId,
                            String title,
                            ArticleSource source,
                            @Nullable String requirementsText,
                            @Nullable LocalDate deadline,
                            String rawDocumentJson,
                            boolean dirtyWhenHasText,
                            Map<String, Object> eventPayload) {
        EditorialOffice office = dataManager.load(EditorialOffice.class).id(officeId).one();
        NormalizedDocument normalized = documentProcessor.normalize(rawDocumentJson);
        boolean hasText = normalized.plainText() != null && !normalized.plainText().isEmpty();

        Article article = dataManager.create(Article.class);
        article.setOffice(office);
        article.setTitle(title);
        article.setState(ArticleState.DRAFT);
        article.setAuthor(membership);
        article.setCurrentAssignee(membership);
        article.setRequirementsText(requirementsText);
        article.setDeadline(deadline);
        article.setSource(source);
        article.setWorkingDraft(normalized.json());
        article.setDraftRevision(0);
        article.setWorkingDraftDirty(dirtyWhenHasText && hasText);

        Article saved = dataManager.save(article);
        eventLog.append(
                EventType.ARTICLE_CREATED,
                office,
                saved,
                membership,
                null,
                null,
                eventPayload);
        // The process starts after the commit; an engine failure never fails the creation.
        articleProcessStarter.startAfterCommit(saved.getId());
        return saved;
    }

    @Transactional
    public Article patch(UUID articleId, ArticlePatchCommand command) {
        Article article = dataManager.load(Article.class).id(articleId).optional()
                .orElseThrow(() -> new ArticleNotFoundException(articleId));
        requirePatchAccess(article);

        List<String> changedFields = new ArrayList<>();
        command.title().ifPresent(title -> {
            if (!Objects.equals(title, article.getTitle())) {
                article.setTitle(title);
                changedFields.add("title");
            }
        });
        command.requirementsText().ifPresent(requirementsText -> {
            if (!Objects.equals(requirementsText, article.getRequirementsText())) {
                article.setRequirementsText(requirementsText);
                changedFields.add("requirementsText");
            }
        });
        if (command.clearDeadline()) {
            if (article.getDeadline() != null) {
                article.setDeadline(null);
                changedFields.add("deadline");
            }
        } else {
            command.deadline().ifPresent(deadline -> {
                if (!Objects.equals(deadline, article.getDeadline())) {
                    article.setDeadline(deadline);
                    changedFields.add("deadline");
                }
            });
        }
        if (changedFields.isEmpty()) {
            return article;
        }
        EditorialOffice office = article.getOffice();
        Article saved = dataManager.save(article);
        eventLog.append(
                EventType.ARTICLE_CHANGED,
                office,
                saved,
                eventLog.resolveActor(office.getId()),
                null,
                null,
                Map.of("fields", changedFields));
        return saved;
    }

    @Transactional(readOnly = true)
    public ArticleListPage list(@Nullable UUID officeId,
                                @Nullable ArticleState state,
                                @Nullable String query,
                                int page,
                                int size) {
        int pageSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
        int firstResult = Math.max(page, 0) * pageSize;

        StringBuilder jpql = new StringBuilder("select a from editlab_Article a where 1=1");
        Map<String, Object> params = new HashMap<>();
        if (officeId != null) {
            jpql.append(" and a.office = :office");
            params.put("office", dataManager.getReference(EditorialOffice.class, officeId));
        }
        if (state != null) {
            jpql.append(" and a.state = :state");
            params.put("state", state.getId());
        }
        if (query != null && !query.isBlank()) {
            jpql.append(" and (lower(a.title) like :q or (a.currentVersion is not null"
                    + " and lower(a.currentVersion.plainText) like :q))");
            params.put("q", "%" + query.toLowerCase() + "%");
        }

        var loader = dataManager.load(Article.class)
                .query(jpql.toString())
                .sort(Sort.by(Sort.Direction.DESC, "createdDate"))
                .firstResult(firstResult)
                .maxResults(pageSize);
        params.forEach(loader::parameter);

        List<Article> items = loader.list();
        long total = countArticles(officeId, state, query);
        return new ArticleListPage(items, total);
    }

    @Transactional(readOnly = true)
    public Optional<Article> get(UUID articleId) {
        return dataManager.load(Article.class).id(articleId).optional();
    }

    private long countArticles(@Nullable UUID officeId,
                               @Nullable ArticleState state,
                               @Nullable String query) {
        StringBuilder jpql = new StringBuilder("select count(a) from editlab_Article a where 1=1");
        Map<String, Object> params = new HashMap<>();
        if (officeId != null) {
            jpql.append(" and a.office = :office");
            params.put("office", dataManager.getReference(EditorialOffice.class, officeId));
        }
        if (state != null) {
            jpql.append(" and a.state = :state");
            params.put("state", state.getId());
        }
        if (query != null && !query.isBlank()) {
            jpql.append(" and (lower(a.title) like :q or (a.currentVersion is not null"
                    + " and lower(a.currentVersion.plainText) like :q))");
            params.put("q", "%" + query.toLowerCase() + "%");
        }
        var loader = dataManager.loadValue(jpql.toString(), Long.class);
        params.forEach(loader::parameter);
        Long count = loader.one();
        return count == null ? 0L : count;
    }

    private void requirePatchAccess(Article article) {
        UUID userId = currentUserService.requireUserId();
        UUID officeId = article.getOffice().getId();
        MembershipRole role = membershipService.findRole(userId, officeId).orElse(null);
        if (role == MembershipRole.EDITOR) {
            return;
        }
        Membership author = article.getAuthor();
        if (author != null && author.getUser() != null && userId.equals(author.getUser().getId())) {
            return;
        }
        throw new AccessDeniedException("User is not allowed to update this article");
    }

    private String initialDocumentJson(ArticleSource source, @Nullable String text, PasteFormat format) {
        return switch (source) {
            case PASTE -> format == PasteFormat.MARKDOWN && text != null && !text.isBlank()
                    ? markdownPasteConverter.toDocumentJson(text)
                    : PastePlainTextConverter.fromPlainText(objectMapper, text == null ? "" : text);
            case WRITER -> PastePlainTextConverter.emptyDocumentJson(objectMapper);
            case UPLOAD -> throw new IllegalArgumentException(
                    "Article source upload is not supported until step 1.6 (importId)");
            default -> throw new IllegalArgumentException("Unsupported article source: " + source.getId());
        };
    }
}