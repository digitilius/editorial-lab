// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.llm;

import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.CheckRun;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.PromptVersion;
import com.digitilius.editoriallab.entity.UsageKind;
import com.digitilius.editoriallab.entity.UsageRecord;
import io.jmix.core.DataManager;
import io.jmix.core.FetchPlan;
import io.jmix.core.security.SystemAuthenticator;
import online.digitilius.llmconnection.runtime.LlmUsage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

@Component
class UsageRecordWriter {

    private static final Logger LOG = LoggerFactory.getLogger(UsageRecordWriter.class);
    static final String USAGE_RECORD_WRITE_FAILED = "usageRecordWriteFailed";

    private final DataManager dataManager;
    private final SystemAuthenticator systemAuthenticator;
    private final LlmTraceWriter llmTraceWriter;

    UsageRecordWriter(
            DataManager dataManager,
            SystemAuthenticator systemAuthenticator,
            LlmTraceWriter llmTraceWriter) {
        this.dataManager = dataManager;
        this.systemAuthenticator = systemAuthenticator;
        this.llmTraceWriter = llmTraceWriter;
    }

    void write(
            CallContext ctx,
            ResolvedConnection resolved,
            PromptVersion promptVersion,
            int attempt,
            LlmUsage usage,
            boolean success,
            String errorCode,
            Duration attemptLatency,
            boolean estimated,
            String systemPrompt,
            String userPrompt,
            String content,
            String model) {
        try {
            systemAuthenticator.withSystem(() -> {
                UsageRecord record = dataManager.create(UsageRecord.class);
                record.setOffice(requireOffice(ctx.officeId()));
                if (ctx.runId() != null) {
                    record.setRun(dataManager.getReference(CheckRun.class, ctx.runId()));
                }
                if (ctx.articleId() != null) {
                    record.setArticle(dataManager.getReference(Article.class, ctx.articleId()));
                }
                record.setBlockId(ctx.blockId());
                if (ctx.membershipId() != null) {
                    record.setMembership(dataManager.getReference(Membership.class, ctx.membershipId()));
                }
                record.setConnection(resolved.modelConnection());
                record.setOwnKey(resolved.ownKey());
                record.setKind(UsageKind.TOKENS);
                record.setPurpose(ctx.purpose());
                record.setPromptVersion(promptVersion);
                record.setAttempt(attempt);
                record.setAt(OffsetDateTime.now(ZoneOffset.UTC));
                record.setSearchCalls(0);
                record.setCostRub(null);

                TokenCounts tokens = resolveTokens(usage, success, systemPrompt, userPrompt, content);
                record.setInputTokens(tokens.input());
                record.setOutputTokens(tokens.output());
                record.setEstimated(estimated || tokens.estimated());
                dataManager.save(record);
                try {
                    llmTraceWriter.write(
                            ctx,
                            record,
                            promptVersion,
                            attempt,
                            model,
                            systemPrompt,
                            userPrompt,
                            content);
                } catch (Exception traceFailure) {
                    LOG.warn(
                            "event=llmTraceWriteFailed correlationId={} officeId={} attempt={} errorCode={}",
                            ctx.correlationId(),
                            ctx.officeId(),
                            attempt,
                            LlmTraceWriter.LLM_TRACE_WRITE_FAILED);
                }
                return null;
            });
        } catch (Exception writeFailure) {
            LOG.warn(
                    "event=usageRecordWriteFailed correlationId={} officeId={} attempt={} errorCode={}",
                    ctx.correlationId(),
                    ctx.officeId(),
                    attempt,
                    USAGE_RECORD_WRITE_FAILED);
        }
    }

    private EditorialOffice requireOffice(UUID officeId) {
        return dataManager.load(EditorialOffice.class)
                .id(officeId)
                .fetchPlan(FetchPlan.INSTANCE_NAME)
                .one();
    }

    private static TokenCounts resolveTokens(
            LlmUsage usage,
            boolean success,
            String systemPrompt,
            String userPrompt,
            String content) {
        if (!success || usage == null) {
            return new TokenCounts(0, 0, false);
        }
        Integer promptTokens = usage.promptTokens();
        Integer completionTokens = usage.completionTokens();
        if (promptTokens != null && completionTokens != null) {
            return new TokenCounts(promptTokens, completionTokens, false);
        }
        int estimatedInput = estimateChars(systemPrompt) + estimateChars(userPrompt);
        int estimatedOutput = estimateChars(content);
        return new TokenCounts(estimatedInput, estimatedOutput, true);
    }

    private static int estimateChars(String text) {
        if (text == null || text.isEmpty()) {
            return 0;
        }
        return Math.max(1, text.length() / 4);
    }

    private record TokenCounts(int input, int output, boolean estimated) {}
}