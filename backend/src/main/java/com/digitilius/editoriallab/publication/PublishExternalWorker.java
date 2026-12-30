// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.publication;

import com.digitilius.editoriallab.conversion.DocumentExportConverter;
import com.digitilius.editoriallab.conversion.PandocException;
import com.digitilius.editoriallab.document.DocumentHeadings;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticlePublication;
import com.digitilius.editoriallab.entity.TextVersion;
import com.digitilius.editoriallab.process.TranslationCycleProcess;
import com.digitilius.editoriallab.process.worker.ExternalJobContext;
import com.digitilius.editoriallab.process.worker.ExternalJobPermanentFailureException;
import com.digitilius.editoriallab.process.worker.ExternalJobResult;
import com.digitilius.editoriallab.process.worker.TranslationJobSupport;
import com.digitilius.editoriallab.publication.adapter.PublicationAdapter;
import com.digitilius.editoriallab.publication.adapter.PublicationAdapterException;
import com.digitilius.editoriallab.publication.adapter.PublicationAdapterRegistry;
import com.digitilius.editoriallab.publication.adapter.PublicationRequest;
import com.digitilius.editoriallab.publication.adapter.PublicationResult;
import io.jmix.core.DataManager;
import io.jmix.core.FetchPlan;
import io.jmix.core.SaveContext;
import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Service("editlab_PublishExternalWorker")
public class PublishExternalWorker {

    private static final Logger log = LoggerFactory.getLogger(PublishExternalWorker.class);

    private final TranslationJobSupport translationJobSupport;
    private final DataManager dataManager;
    private final PublicationTargetResolver targetResolver;
    private final PublicationCredentialsEncryptor credentialsEncryptor;
    private final PublicationAdapterRegistry adapterRegistry;
    private final PublicationHtmlBuilder htmlBuilder;
    private final DocumentExportConverter documentExportConverter;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate writeTransaction;
    private final ArticlePublicationMapper publicationMapper;

    public PublishExternalWorker(
            TranslationJobSupport translationJobSupport,
            DataManager dataManager,
            PublicationTargetResolver targetResolver,
            PublicationCredentialsEncryptor credentialsEncryptor,
            PublicationAdapterRegistry adapterRegistry,
            PublicationHtmlBuilder htmlBuilder,
            DocumentExportConverter documentExportConverter,
            ObjectMapper objectMapper,
            PlatformTransactionManager transactionManager,
            ArticlePublicationMapper publicationMapper) {
        this.translationJobSupport = translationJobSupport;
        this.dataManager = dataManager;
        this.targetResolver = targetResolver;
        this.credentialsEncryptor = credentialsEncryptor;
        this.adapterRegistry = adapterRegistry;
        this.htmlBuilder = htmlBuilder;
        this.documentExportConverter = documentExportConverter;
        this.objectMapper = objectMapper;
        this.publicationMapper = publicationMapper;
        this.writeTransaction = new TransactionTemplate(transactionManager);
        this.writeTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public ExternalJobResult publish(ExternalJobContext context) throws Exception {
        translationJobSupport.requireElementId(context, "stPublish");
        UUID officeId = context.officeId();
        UUID articleId = translationJobSupport.resolveArticleId(context);
        String targetKey = stringVariable(context, TranslationCycleProcess.VAR_TARGET_KEY);

        LoadedState state = loadState(articleId, officeId);
        if (state.publication() != null && state.publication().getExternalId() != null
                && !state.publication().getExternalId().isBlank()) {
            log.info("publish.article skipped for article {}: externalId already set", articleId);
            return ExternalJobResult.EMPTY;
        }

        PublicationTargetResolver.Resolution resolution = targetResolver.resolve(
                officeId,
                targetKey,
                state.publication() == null ? null : state.publication().getTargetId());
        if (resolution instanceof PublicationTargetResolver.Resolution.Manual manual) {
            log.info(
                    "publish.article manual path for article {} in office {}: {}",
                    articleId,
                    officeId,
                    manual.reason());
            return ExternalJobResult.EMPTY;
        }
        var target = ((PublicationTargetResolver.Resolution.Use) resolution).target();

        PublicationAdapter adapter = adapterRegistry.find(target.getAdapterType())
                .orElseThrow(() -> new ExternalJobPermanentFailureException(
                        "Unknown publication adapterType: " + target.getAdapterType()));

        TextVersion version = state.article().getCurrentVersion();
        if (version == null || version.getDocument() == null || version.getDocument().isBlank()) {
            throw new ExternalJobPermanentFailureException("Article has no committed text version to publish");
        }

        // Publication metadata is optional (the row is created only by PUT /articles/{id}/publication).
        ArticlePublication publication = state.publication();
        if (publication == null) {
            publication = dataManager.create(ArticlePublication.class);
            publication.setOffice(state.article().getOffice());
            publication.setArticle(state.article());
            publication.setAiDisclosure(false);
        }

        JsonNode document;
        try {
            document = objectMapper.readTree(version.getDocument());
        } catch (Exception exception) {
            throw new ExternalJobPermanentFailureException("Stored document is invalid JSON", exception);
        }
        String headingTitle = DocumentHeadings.firstHeadingPlainText(document);
        boolean titleFromFirstHeading = !headingTitle.isBlank();
        String publicationTitle = titleFromFirstHeading ? headingTitle : state.article().getTitle();
        JsonNode bodyDocument =
                DocumentHeadings.documentForPublicationBody(document, titleFromFirstHeading);
        String bodyHtml;
        try {
            bodyHtml = documentExportConverter.toHtml(bodyDocument, mediaId -> null);
        } catch (PandocException exception) {
            throw new ExternalJobPermanentFailureException("Document conversion failed", exception);
        }
        String fullHtml = htmlBuilder.buildFullContent(bodyHtml, state.article(), publication, null);
        Map<String, String> credentials;
        try {
            credentials = credentialsEncryptor.decryptJson(target.getCredentialsEncrypted());
        } catch (RuntimeException exception) {
            throw new ExternalJobPermanentFailureException("Cannot decrypt publication credentials", exception);
        }
        URI endpoint;
        try {
            endpoint = URI.create(target.getEndpoint());
        } catch (IllegalArgumentException exception) {
            throw new ExternalJobPermanentFailureException("Invalid publication endpoint", exception);
        }

        var apiPub = publicationMapper.toApi(state.article(), publication);
        PublicationRequest request = new PublicationRequest(
                articleId + ":" + context.jobId(),
                articleId,
                publicationTitle,
                fullHtml,
                publicationSlug(articleId),
                apiPub.getCategories() == null ? List.of() : apiPub.getCategories(),
                apiPub.getTags() == null ? List.of() : apiPub.getTags(),
                endpoint,
                credentials,
                publication.getEditorNote(),
                publication.getAttribution(),
                Boolean.TRUE.equals(publication.getAiDisclosure()),
                null,
                null);

        PublicationResult result;
        try {
            result = adapter.publish(request);
        } catch (PublicationAdapterException exception) {
            if (exception.retryable()) {
                throw exception;
            }
            throw new ExternalJobPermanentFailureException(exception.getMessage(), exception);
        }

        UUID targetId = target.getId();
        writeTransaction.executeWithoutResult(tx -> persistSuccess(articleId, targetId, result));
        log.info("publish.article completed for article {} → {}", articleId, result.externalUrl());
        return ExternalJobResult.EMPTY;
    }

    private LoadedState loadState(UUID articleId, UUID officeId) throws ExternalJobPermanentFailureException {
        Article article = dataManager.load(Article.class)
                .id(articleId)
                .fetchPlan(fp -> fp.addFetchPlan(FetchPlan.BASE)
                        .add("office", FetchPlan.INSTANCE_NAME)
                        .add("author", b -> b.addFetchPlan(FetchPlan.BASE)
                                .add("user", FetchPlan.INSTANCE_NAME)
                                .add("role"))
                        .add("digestItem", b -> b.addFetchPlan(FetchPlan.BASE)
                                .add("feedSource", FetchPlan.INSTANCE_NAME))
                        .add("currentVersion", FetchPlan.BASE))
                .optional()
                .orElse(null);
        if (article == null || article.getOffice() == null || !officeId.equals(article.getOffice().getId())) {
            throw new ExternalJobPermanentFailureException("Article not found: " + articleId);
        }
        ArticlePublication publication = dataManager.load(ArticlePublication.class)
                .query("select p from editlab_ArticlePublication p where p.article.id = :articleId")
                .parameter("articleId", articleId)
                .optional()
                .orElse(null);
        return new LoadedState(article, publication);
    }

    private void persistSuccess(UUID articleId, UUID targetId, PublicationResult result) {
        Article article = dataManager.load(Article.class).id(articleId).one();
        ArticlePublication publication = dataManager.load(ArticlePublication.class)
                .query("select p from editlab_ArticlePublication p where p.article.id = :articleId")
                .parameter("articleId", articleId)
                .optional()
                .orElseGet(() -> {
                    ArticlePublication created = dataManager.create(ArticlePublication.class);
                    created.setOffice(article.getOffice());
                    created.setArticle(article);
                    created.setAiDisclosure(false);
                    return created;
                });
        publication.setExternalId(result.externalId());
        publication.setExternalUrl(result.externalUrl());
        publication.setTargetId(targetId);
        article.setPublishedUrl(result.externalUrl());
        dataManager.save(new SaveContext().saving(publication, article));
    }

    private static String publicationSlug(UUID articleId) {
        return "editlab-" + articleId.toString().toLowerCase();
    }

    @Nullable
    private static String stringVariable(ExternalJobContext context, String name) {
        Object raw = context.variables().get(name);
        if (raw == null) {
            return null;
        }
        String text = raw.toString().strip();
        return text.isEmpty() ? null : text;
    }

    private record LoadedState(Article article, @Nullable ArticlePublication publication) {}
}
