// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.translation;

import com.digitilius.editoriallab.document.DocumentProcessor;
import com.digitilius.editoriallab.document.DocumentValidationException;
import com.digitilius.editoriallab.document.NormalizedDocument;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.Purpose;
import com.digitilius.editoriallab.llm.CallContext;
import com.digitilius.editoriallab.llm.LlmException;
import com.digitilius.editoriallab.llm.LlmGateway;
import com.digitilius.editoriallab.llm.LlmRequest;
import com.digitilius.editoriallab.llm.LlmResult;
import com.digitilius.editoriallab.process.worker.ExternalJobPermanentFailureException;
import com.digitilius.editoriallab.service.VersionService;
import io.jmix.core.DataManager;
import io.jmix.core.FetchPlan;
import io.jmix.core.security.SystemAuthenticator;
import java.util.Objects;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

@Service("editlab_TranslationReviseService")
public class TranslationReviseService {

    private static final Logger LOG = LoggerFactory.getLogger(TranslationReviseService.class);

    private final DataManager dataManager;
    private final SystemAuthenticator systemAuthenticator;
    private final TranslationOriginalTextService originalTextService;
    private final TranslationReviseContextBuilder contextBuilder;
    private final TranslationReviseJobIdempotency jobIdempotency;
    private final LlmGateway llmGateway;
    private final DocumentProcessor documentProcessor;
    private final TranslationDocumentSanitizer documentSanitizer;
    private final VersionService versionService;
    private final TransactionTemplate readTransaction;
    private final TransactionTemplate writeTransaction;

    public TranslationReviseService(
            DataManager dataManager,
            SystemAuthenticator systemAuthenticator,
            TranslationOriginalTextService originalTextService,
            TranslationReviseContextBuilder contextBuilder,
            TranslationReviseJobIdempotency jobIdempotency,
            LlmGateway llmGateway,
            DocumentProcessor documentProcessor,
            TranslationDocumentSanitizer documentSanitizer,
            VersionService versionService,
            PlatformTransactionManager transactionManager) {
        this.dataManager = dataManager;
        this.systemAuthenticator = systemAuthenticator;
        this.originalTextService = originalTextService;
        this.contextBuilder = contextBuilder;
        this.jobIdempotency = jobIdempotency;
        this.llmGateway = llmGateway;
        this.documentProcessor = documentProcessor;
        this.documentSanitizer = documentSanitizer;
        this.versionService = versionService;
        this.readTransaction = new TransactionTemplate(transactionManager);
        this.readTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.readTransaction.setReadOnly(true);
        this.writeTransaction = new TransactionTemplate(transactionManager);
        this.writeTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public void runRevise(UUID articleId, UUID officeId, String jobId, UUID agentMembershipId) throws Exception {
        if (jobIdempotency.isAlreadyCommittedForJob(articleId, jobId)) {
            return;
        }

        RevisePrecheck precheck = systemAuthenticator.withSystem(() -> readTransaction.execute(status -> precheckRevise(articleId, officeId)));
        if (precheck == RevisePrecheck.NOT_FOUND) {
            throw new ExternalJobPermanentFailureException("Article not found: " + articleId);
        }
        if (precheck == RevisePrecheck.OFFICE_MISMATCH) {
            throw new ExternalJobPermanentFailureException(
                    "Article " + articleId + " does not belong to office " + officeId);
        }
        if (precheck == RevisePrecheck.NOT_TRANSLATION) {
            throw new ExternalJobPermanentFailureException("Article is not a translation: " + articleId);
        }
        if (precheck == RevisePrecheck.NO_VERSION) {
            throw new ExternalJobPermanentFailureException("Article has no committed version: " + articleId);
        }

        TranslationOriginalTextService.ResolvedOriginal original = originalTextService.resolvePlainText(articleId);

        LlmRequest<JsonNode> request = contextBuilder.buildReviseRequest(articleId, officeId, original);
        String correlationId = "translation-revise-" + articleId + "-" + jobId;
        CallContext callContext = new CallContext(
                officeId, articleId, null, null, agentMembershipId, Purpose.WRITING, correlationId);

        LlmResult<JsonNode> llmResult;
        try {
            llmResult = llmGateway.call(callContext, request);
        } catch (LlmException ex) {
            TranslationLlmFailures.throwIfPermanentLlm(ex);
            throw ex;
        }

        String canonicalDocument = extractCanonicalDocument(llmResult.value());

        systemAuthenticator.withSystem(() -> {
            writeTransaction.executeWithoutResult(status -> versionService.commitAgentTranslationRevision(
                    articleId,
                    canonicalDocument,
                    llmResult.model(),
                    llmResult.promptVersionId(),
                    agentMembershipId,
                    jobId));
            return null;
        });
    }

    private RevisePrecheck precheckRevise(UUID articleId, UUID officeId) {
        Article article = dataManager.load(Article.class)
                .id(articleId)
                .fetchPlan(fp -> fp.addFetchPlan(FetchPlan.BASE)
                        .add("office", FetchPlan.INSTANCE_NAME)
                        .add("currentVersion", FetchPlan.INSTANCE_NAME))
                .optional()
                .orElse(null);
        if (article == null) {
            return RevisePrecheck.NOT_FOUND;
        }
        if (!Objects.equals(article.getOffice().getId(), officeId)) {
            return RevisePrecheck.OFFICE_MISMATCH;
        }
        if (article.getTranslationMode() == null && article.getDigestItem() == null) {
            return RevisePrecheck.NOT_TRANSLATION;
        }
        if (article.getCurrentVersion() == null) {
            return RevisePrecheck.NO_VERSION;
        }
        return RevisePrecheck.READY;
    }

    private String extractCanonicalDocument(JsonNode payload) throws Exception {
        if (payload == null || !payload.isObject()) {
            throw new Exception("Translation revise LLM response has invalid shape");
        }
        JsonNode documentNode = payload.get("document");
        if (documentNode == null || !documentNode.isObject()) {
            throw new Exception("Translation revise LLM response has no document object");
        }
        try {
            NormalizedDocument normalized =
                    documentProcessor.normalize(documentSanitizer.sanitize(documentNode));
            return documentProcessor.canonicalJson().canonicalize(normalized.document());
        } catch (DocumentValidationException validationFailure) {
            TranslationDocumentSanitizer.logNormalizationFailure(LOG, validationFailure);
            String reason = TranslationDocumentSanitizer.conciseReason(validationFailure);
            throw new Exception("Translation revise document normalization failed: " + reason, validationFailure);
        } catch (RuntimeException normalizeFailure) {
            LOG.warn("Translation revise document normalization failed: {}", normalizeFailure.getMessage());
            throw new Exception(
                    "Translation revise document normalization failed: "
                            + (normalizeFailure.getMessage() == null ? "unknown error" : normalizeFailure.getMessage()),
                    normalizeFailure);
        }
    }

    private enum RevisePrecheck {
        NOT_FOUND,
        OFFICE_MISMATCH,
        NOT_TRANSLATION,
        NO_VERSION,
        READY
    }
}