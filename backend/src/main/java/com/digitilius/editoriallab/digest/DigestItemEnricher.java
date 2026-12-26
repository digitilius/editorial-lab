// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.digest;

import com.digitilius.editoriallab.digest.llm.DigestItemEnricherRequestBuilder;
import com.digitilius.editoriallab.entity.Purpose;
import com.digitilius.editoriallab.llm.CallContext;
import com.digitilius.editoriallab.llm.LlmException;
import com.digitilius.editoriallab.llm.LlmGateway;
import com.digitilius.editoriallab.llm.LlmRequest;
import com.digitilius.editoriallab.llm.LlmResult;
import com.digitilius.editoriallab.llm.PromptNotApprovedException;
import tools.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component("editlab_DigestItemEnricher")
public class DigestItemEnricher {

    static final int BATCH_SIZE = 10;

    private static final Logger log = LoggerFactory.getLogger(DigestItemEnricher.class);

    private final LlmGateway llmGateway;
    private final DigestItemEnricherRequestBuilder requestBuilder;

    public DigestItemEnricher(LlmGateway llmGateway, DigestItemEnricherRequestBuilder requestBuilder) {
        this.llmGateway = llmGateway;
        this.requestBuilder = requestBuilder;
    }

    public List<EnrichedFeedItem> enrich(
            UUID digestId,
            UUID officeId,
            UUID membershipId,
            DigestPeriodResolver.EffectivePeriod period,
            List<CollectedFeedItem> items) {
        if (items.isEmpty()) {
            return List.of();
        }
        CallContext callContext = new CallContext(
                officeId,
                null,
                null,
                null,
                membershipId,
                Purpose.WRITING,
                "digest-collect-" + digestId);
        List<EnrichedFeedItem> enriched = new ArrayList<>(items.size());
        boolean skipLlm = false;
        for (int offset = 0; offset < items.size(); offset += BATCH_SIZE) {
            List<CollectedFeedItem> batch =
                    items.subList(offset, Math.min(offset + BATCH_SIZE, items.size()));
            if (skipLlm) {
                for (CollectedFeedItem item : batch) {
                    enriched.add(fallback(item));
                }
                continue;
            }
            try {
                Map<Integer, BatchEnrichment> batchResult = callBatch(callContext, batch, period);
                for (int i = 0; i < batch.size(); i++) {
                    CollectedFeedItem item = batch.get(i);
                    BatchEnrichment match = batchResult.get(i);
                    if (match != null) {
                        enriched.add(new EnrichedFeedItem(item, match.summary(), match.recommendation()));
                    } else {
                        enriched.add(fallback(item));
                    }
                }
            } catch (LlmException exception) {
                log.warn("Digest {} LLM batch failed: {}", digestId, exception.getMessage());
                if (isNoConnection(exception) || exception instanceof PromptNotApprovedException) {
                    skipLlm = true;
                }
                for (CollectedFeedItem item : batch) {
                    enriched.add(fallback(item));
                }
            } catch (RuntimeException exception) {
                log.warn("Digest {} LLM batch error: {}", digestId, exception.getMessage(), exception);
                for (CollectedFeedItem item : batch) {
                    enriched.add(fallback(item));
                }
            }
        }
        return enriched;
    }

    private Map<Integer, BatchEnrichment> callBatch(
            CallContext callContext,
            List<CollectedFeedItem> batch,
            DigestPeriodResolver.EffectivePeriod period)
            throws LlmException, PromptNotApprovedException {
        LlmRequest<JsonNode> request = requestBuilder.buildBatchRequest(batch, period);
        LlmResult<JsonNode> result = llmGateway.call(callContext, request);
        return parseBatchResponse(result.value(), batch.size());
    }

    static Map<Integer, BatchEnrichment> parseBatchResponse(JsonNode root, int expectedSize) {
        Map<Integer, BatchEnrichment> map = new HashMap<>();
        if (root == null || !root.has("items") || !root.get("items").isArray()) {
            return map;
        }
        for (JsonNode entry : root.get("items")) {
            if (!entry.has("index") || !entry.has("summary")) {
                continue;
            }
            int index = entry.get("index").asInt(-1);
            if (index < 0 || index >= expectedSize) {
                continue;
            }
            String summary = entry.get("summary").asString("").strip();
            if (summary.isEmpty()) {
                continue;
            }
            String recommendation = null;
            if (entry.has("recommendation") && !entry.get("recommendation").isNull()) {
                String text = entry.get("recommendation").asString("").strip();
                if (!text.isEmpty()) {
                    recommendation = text;
                }
            }
            map.put(index, new BatchEnrichment(summary, recommendation));
        }
        return map;
    }

    private static EnrichedFeedItem fallback(CollectedFeedItem item) {
        String summary = DigestSnippetSupport.fallbackSummary(item.snippet(), item.title());
        return new EnrichedFeedItem(item, summary, null);
    }

    private static boolean isNoConnection(LlmException exception) {
        return "connectionNotConfigured".equals(exception.getCode());
    }

    record BatchEnrichment(String summary, String recommendation) {}

    public record EnrichedFeedItem(CollectedFeedItem item, String summary, String recommendation) {}
}