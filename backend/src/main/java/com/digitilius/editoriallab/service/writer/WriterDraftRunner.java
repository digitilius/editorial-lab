// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service.writer;

import com.digitilius.editoriallab.document.DocumentProcessor;
import com.digitilius.editoriallab.document.NormalizedDocument;
import com.digitilius.editoriallab.entity.Purpose;
import com.digitilius.editoriallab.llm.CallContext;
import com.digitilius.editoriallab.process.WriterTaskService;
import com.digitilius.editoriallab.service.AgentIdentityService;
import com.digitilius.editoriallab.service.VersionService;
import com.digitilius.editoriallab.llm.LlmException;
import com.digitilius.editoriallab.llm.LlmGateway;
import com.digitilius.editoriallab.llm.LlmRequest;
import com.digitilius.editoriallab.llm.LlmResult;
import io.jmix.core.security.SystemAuthenticator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@Component("editlab_WriterDraftRunner")
public class WriterDraftRunner {

    private static final Logger LOG = LoggerFactory.getLogger(WriterDraftRunner.class);

    private final SystemAuthenticator systemAuthenticator;
    private final LlmGateway llmGateway;
    private final WriterDraftContextBuilder contextBuilder;
    private final WriterDestampApplier destampApplier;
    private final DocumentProcessor documentProcessor;
    private final VersionService versionService;
    private final AgentIdentityService agentIdentityService;
    private final WriterTaskService writerTaskService;
    private final WriterDraftRegistry registry;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

    public WriterDraftRunner(
            SystemAuthenticator systemAuthenticator,
            LlmGateway llmGateway,
            WriterDraftContextBuilder contextBuilder,
            WriterDestampApplier destampApplier,
            DocumentProcessor documentProcessor,
            VersionService versionService,
            AgentIdentityService agentIdentityService,
            WriterTaskService writerTaskService,
            WriterDraftRegistry registry) {
        this.systemAuthenticator = systemAuthenticator;
        this.llmGateway = llmGateway;
        this.contextBuilder = contextBuilder;
        this.destampApplier = destampApplier;
        this.documentProcessor = documentProcessor;
        this.versionService = versionService;
        this.agentIdentityService = agentIdentityService;
        this.writerTaskService = writerTaskService;
        this.registry = registry;
    }

    public void startAfterCommit(DraftStart start) {
        executor.execute(() -> systemAuthenticator.withSystem(() -> {
            runJob(start);
            return null;
        }));
    }

    public record DraftStart(
            UUID articleId,
            UUID officeId,
            UUID initiatorUserId,
            UUID membershipId,
            UUID jobId) {}

    private void runJob(DraftStart start) {
        try {
            String correlationId = "writer-draft-" + start.articleId() + "-" + start.jobId();
            CallContext callContext = new CallContext(
                    start.officeId(),
                    start.articleId(),
                    null,
                    null,
                    start.membershipId(),
                    Purpose.WRITING,
                    correlationId);

            LlmRequest<JsonNode> draftReq = contextBuilder.buildDraftRequest(start.articleId(), start.officeId());
            LlmResult<JsonNode> draftResult;
            try {
                draftResult = llmGateway.call(callContext, draftReq);
            } catch (LlmException ex) {
                LOG.warn(
                        "event=writerDraftFailed articleId={} jobId={} phase=draft reason=llm",
                        start.articleId(),
                        start.jobId());
                return;
            }

            JsonNode payload = draftResult.value();
            if (payload == null || !payload.isObject()) {
                LOG.warn("event=writerDraftFailed articleId={} jobId={} phase=draft reason=shape", start.articleId(), start.jobId());
                return;
            }
            JsonNode documentNode = payload.get("document");
            if (documentNode == null || !documentNode.isObject()) {
                LOG.warn(
                        "event=writerDraftFailed articleId={} jobId={} phase=draft reason=noDocument",
                        start.articleId(),
                        start.jobId());
                return;
            }

            NormalizedDocument normalized;
            try {
                normalized = documentProcessor.normalize(documentNode);
            } catch (RuntimeException normalizeFailure) {
                LOG.warn(
                        "event=writerDraftFailed articleId={} jobId={} phase=draft reason=normalize",
                        start.articleId(),
                        start.jobId());
                return;
            }

            JsonNode docAfterDestamp = runDestampBestEffort(callContext, normalized, start);

            String canonicalCandidate;
            try {
                NormalizedDocument finalDoc = documentProcessor.normalize(docAfterDestamp);
                canonicalCandidate = documentProcessor.canonicalJson().canonicalize(finalDoc.document());
            } catch (RuntimeException finalizeFailure) {
                canonicalCandidate = documentProcessor.canonicalJson().canonicalize(normalized.document());
            }
            final String canonicalResult = canonicalCandidate;

            systemAuthenticator.withSystem(() -> {
                var agent = agentIdentityService.ensureAgent(start.officeId());
                versionService.commitAgentFirstVersion(
                        start.articleId(),
                        canonicalResult,
                        draftResult.model(),
                        draftResult.promptVersionId(),
                        agent.getId());
                try {
                    writerTaskService.completeWriterTask(start.articleId());
                } catch (RuntimeException ex) {
                    LOG.warn(
                            "event=writerDraftCompleteTaskFailed articleId={} type={}",
                            start.articleId(),
                            ex.getClass().getName());
                }
                return null;
            });
        } catch (RuntimeException unexpected) {
            LOG.warn(
                    "event=writerDraftFailed articleId={} jobId={} type={}",
                    start.articleId(),
                    start.jobId(),
                    unexpected.getClass().getName());
        } finally {
            registry.remove(start.articleId());
        }
    }

    private JsonNode runDestampBestEffort(CallContext callContext, NormalizedDocument normalized, DraftStart start) {
        JsonNode docRoot = normalized.document();
        LlmRequest<JsonNode> destampReq = contextBuilder.buildDestampRequest(docRoot, start.officeId());
        try {
            LlmResult<JsonNode> destampResult = llmGateway.call(callContext, destampReq);
            JsonNode response = destampResult.value();
            if (response == null || !response.isObject()) {
                LOG.warn("event=writerDestampSkipped articleId={} jobId={} reason=shape", start.articleId(), start.jobId());
                return docRoot;
            }
            JsonNode edited = destampApplier.applyChanges(docRoot, response);
            try {
                return documentProcessor.normalize(edited).document();
            } catch (RuntimeException normalizeAfterEdits) {
                LOG.warn(
                        "event=writerDestampSkipped articleId={} jobId={} reason=normalizeAfterEdits",
                        start.articleId(),
                        start.jobId());
                return docRoot;
            }
        } catch (LlmException ex) {
            LOG.warn("event=writerDestampSkipped articleId={} jobId={} reason=llm", start.articleId(), start.jobId());
            return docRoot;
        }
    }
}