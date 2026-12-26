// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.translation;

import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.SourceDocument;
import com.digitilius.editoriallab.entity.SourceDocumentKind;
import com.digitilius.editoriallab.process.worker.ExternalJobPermanentFailureException;
import com.digitilius.editoriallab.sources.url.UrlFetchFailureReason;
import com.digitilius.editoriallab.sources.url.UrlSourceTextExtractor;
import com.digitilius.editoriallab.sources.url.UrlSourceValidator;
import io.jmix.core.DataManager;
import io.jmix.core.security.SystemAuthenticator;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

@Service("editlab_TranslationOriginalTextService")
public class TranslationOriginalTextService {

    public record ResolvedOriginal(String text, String url, String title) {}

    private final DataManager dataManager;
    private final SystemAuthenticator systemAuthenticator;
    private final UrlSourceTextExtractor urlSourceTextExtractor;
    private final TransactionTemplate readTransaction;
    private final TransactionTemplate writeTransaction;

    public TranslationOriginalTextService(
            DataManager dataManager,
            SystemAuthenticator systemAuthenticator,
            UrlSourceTextExtractor urlSourceTextExtractor,
            PlatformTransactionManager transactionManager) {
        this.dataManager = dataManager;
        this.systemAuthenticator = systemAuthenticator;
        this.urlSourceTextExtractor = urlSourceTextExtractor;
        this.readTransaction = new TransactionTemplate(transactionManager);
        this.readTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.readTransaction.setReadOnly(true);
        this.writeTransaction = new TransactionTemplate(transactionManager);
        this.writeTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public ResolvedOriginal resolvePlainText(UUID articleId) throws Exception {
        SourceRow row = systemAuthenticator.withSystem(() -> readTransaction.execute(status -> loadUrlSource(articleId)));
        if (row == null) {
            throw new ExternalJobPermanentFailureException("Article has no URL source document: " + articleId);
        }
        String storedText = row.text() == null ? "" : row.text().strip();
        if (!storedText.isEmpty()) {
            return new ResolvedOriginal(storedText, nullToEmpty(row.url()), nullToEmpty(row.title()));
        }
        String rawUrl = row.url();
        if (rawUrl == null || rawUrl.isBlank()) {
            throw new ExternalJobPermanentFailureException("URL source has no URL and no stored text for article " + articleId);
        }
        final String normalizedUrl;
        try {
            normalizedUrl = UrlSourceValidator.validateAndNormalize(rawUrl);
        } catch (RuntimeException validation) {
            throw new ExternalJobPermanentFailureException("Invalid URL source for article " + articleId, validation);
        }

        UrlSourceTextExtractor.Outcome outcome = urlSourceTextExtractor.extract(normalizedUrl);
        if (outcome.failureReason() != null) {
            if (TranslationLlmFailures.isRetryableUrlFailure(outcome.failureReason())) {
                throw new Exception("URL fetch failed (" + outcome.failureReason() + "): " + normalizedUrl);
            }
            throw new ExternalJobPermanentFailureException(
                    "URL fetch failed permanently (" + outcome.failureReason() + "): " + normalizedUrl);
        }
        String extracted = outcome.text() == null ? "" : outcome.text().strip();
        if (extracted.isEmpty()) {
            throw new ExternalJobPermanentFailureException("Empty extracted text for article " + articleId);
        }

        systemAuthenticator.withSystem(() -> {
            writeTransaction.executeWithoutResult(status -> cacheExtractedText(row.sourceId(), extracted, outcome.pageTitle(), row.title()));
            return null;
        });

        String title = row.title();
        if ((title == null || title.isBlank()) && outcome.pageTitle() != null && !outcome.pageTitle().isBlank()) {
            title = outcome.pageTitle().strip();
        }
        return new ResolvedOriginal(extracted, normalizedUrl, nullToEmpty(title));
    }

    private void cacheExtractedText(UUID sourceId, String text, String pageTitle, String existingTitle) {
        SourceDocument source = dataManager.load(SourceDocument.class).id(sourceId).optional().orElse(null);
        if (source == null) {
            return;
        }
        source.setText(text);
        if ((existingTitle == null || existingTitle.isBlank())
                && pageTitle != null
                && !pageTitle.isBlank()) {
            source.setTitle(pageTitle.strip());
        }
        dataManager.save(source);
    }

    private SourceRow loadUrlSource(UUID articleId) {
        Article article = dataManager.load(Article.class).id(articleId).optional().orElse(null);
        if (article == null) {
            return null;
        }
        SourceDocument source = dataManager.load(SourceDocument.class)
                .query("select s from editlab_SourceDocument s where s.article.id = :articleId and s.kind = :kind")
                .parameter("articleId", articleId)
                .parameter("kind", SourceDocumentKind.URL.getId())
                .optional()
                .orElse(null);
        if (source == null) {
            return null;
        }
        return new SourceRow(source.getId(), source.getText(), source.getUrl(), source.getTitle());
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    private record SourceRow(UUID sourceId, String text, String url, String title) {}
}