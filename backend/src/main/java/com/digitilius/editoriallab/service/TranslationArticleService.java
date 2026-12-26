// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.document.DocumentProcessor;
import com.digitilius.editoriallab.document.NormalizedDocument;
import com.digitilius.editoriallab.document.PastePlainTextConverter;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticleState;
import com.digitilius.editoriallab.entity.DigestItem;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.SourceDocument;
import com.digitilius.editoriallab.entity.SourceDocumentKind;
import com.digitilius.editoriallab.entity.TranslationMode;
import io.jmix.core.DataManager;
import io.jmix.core.FetchPlan;
import io.jmix.core.TimeSource;
import io.jmix.core.security.SystemAuthenticator;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

@Service("editlab_TranslationArticleService")
public class TranslationArticleService {

    private final DataManager dataManager;
    private final AgentIdentityService agentIdentityService;
    private final DocumentProcessor documentProcessor;
    private final ObjectMapper objectMapper;
    private final TimeSource timeSource;
    private final SystemAuthenticator systemAuthenticator;

    public TranslationArticleService(DataManager dataManager,
                                     AgentIdentityService agentIdentityService,
                                     DocumentProcessor documentProcessor,
                                     ObjectMapper objectMapper,
                                     TimeSource timeSource,
                                     SystemAuthenticator systemAuthenticator) {
        this.dataManager = dataManager;
        this.agentIdentityService = agentIdentityService;
        this.documentProcessor = documentProcessor;
        this.objectMapper = objectMapper;
        this.timeSource = timeSource;
        this.systemAuthenticator = systemAuthenticator;
    }

    /**
     * Creates a translation article and URL source for a digest item when it does not exist yet.
     *
     * @return saved article (existing when already linked)
     */
    public Article createFromDigestItemIfAbsent(DigestItem item) {
        return systemAuthenticator.withSystem(() -> createFromDigestItemIfAbsentInternal(item));
    }

    private Article createFromDigestItemIfAbsentInternal(DigestItem item) {
        if (item.getCreatedArticle() != null) {
            return item.getCreatedArticle();
        }
        Article existing = dataManager.load(Article.class)
                .query("select a from editlab_Article a where a.digestItem.id = :itemId")
                .parameter("itemId", item.getId())
                .optional()
                .orElse(null);
        if (existing != null) {
            return existing;
        }

        DigestItem managed = dataManager.load(DigestItem.class)
                .id(item.getId())
                .fetchPlan(builder -> builder.addFetchPlan(FetchPlan.BASE)
                        .add("digest", d -> d.add("office", FetchPlan.BASE)))
                .one();
        EditorialOffice office = managed.getDigest().getOffice();
        Membership author = agentIdentityService.findAgentMembership(office.getId())
                .orElseGet(() -> systemAuthenticator.withSystem(() -> agentIdentityService.ensureAgent(office.getId())));

        String title = managed.getTitle();
        if (title != null && title.length() > 255) {
            title = title.substring(0, 255);
        }

        TranslationMode mode = managed.getTranslationMode() != null
                ? managed.getTranslationMode()
                : TranslationMode.FULL;

        String emptyDoc = PastePlainTextConverter.emptyDocumentJson(objectMapper);
        NormalizedDocument normalized = documentProcessor.normalize(emptyDoc);

        Article article = dataManager.create(Article.class);
        article.setOffice(office);
        article.setTitle(title);
        article.setState(ArticleState.DRAFT);
        article.setAuthor(author);
        article.setCurrentAssignee(author);
        article.setSource(null);
        article.setWorkingDraft(normalized.json());
        article.setDraftRevision(0);
        article.setWorkingDraftDirty(false);
        article.setTranslationMode(mode);
        article.setDigestItem(managed);
        Article saved = dataManager.save(article);

        SourceDocument source = dataManager.create(SourceDocument.class);
        source.setArticle(saved);
        source.setOffice(office);
        source.setKind(SourceDocumentKind.URL);
        source.setTitle(title);
        source.setText("");
        source.setUrl(managed.getSourceUrl());
        source.setAddedBy(author);
        source.setAddedAt(timeSource.now().toOffsetDateTime());
        dataManager.save(source);

        managed.setCreatedArticle(saved);
        dataManager.save(managed);

        return saved;
    }
}