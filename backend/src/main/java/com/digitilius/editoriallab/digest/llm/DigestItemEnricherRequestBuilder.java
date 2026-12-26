// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.digest.llm;

import com.digitilius.editoriallab.digest.CollectedFeedItem;
import com.digitilius.editoriallab.digest.DigestPeriodResolver;
import com.digitilius.editoriallab.llm.JsonSchema;
import com.digitilius.editoriallab.llm.LlmRequest;
import tools.jackson.databind.JsonNode;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

@Component("editlab_DigestItemEnricherRequestBuilder")
public class DigestItemEnricherRequestBuilder {

    private static final String PROMPT_CODE = "digest.item_enrich";

    private final DigestSchemaLoader schemaLoader;

    public DigestItemEnricherRequestBuilder(DigestSchemaLoader schemaLoader) {
        this.schemaLoader = schemaLoader;
    }

    public LlmRequest<JsonNode> buildBatchRequest(
            List<CollectedFeedItem> batch, DigestPeriodResolver.EffectivePeriod period) {
        Map<String, Object> vars = new HashMap<>();
        vars.put("items", formatItems(batch));
        vars.put("period", formatPeriod(period));
        JsonSchema schema =
                schemaLoader.load(PlatformDigestPromptCatalog.ALL.getFirst().outputSchemaBaseName());
        return new LlmRequest<JsonNode>(PROMPT_CODE, vars, List.of(), JsonNode.class, schema, null, null);
    }

    private static String formatPeriod(DigestPeriodResolver.EffectivePeriod period) {
        return period.periodStart() + " — " + period.periodEnd();
    }

    private static String formatItems(List<CollectedFeedItem> batch) {
        StringBuilder builder = new StringBuilder();
        for (int index = 0; index < batch.size(); index++) {
            CollectedFeedItem item = batch.get(index);
            builder.append(index).append(". ");
            builder.append("title: ").append(safe(item.title())).append('\n');
            builder.append("   url: ").append(item.normalizedUrl()).append('\n');
            builder
                    .append("   sourceTitle: ")
                    .append(safe(item.sourceTitle()))
                    .append('\n');
            builder.append("   snippet: ").append(safe(item.snippet())).append("\n\n");
        }
        return builder.toString().strip();
    }

    private static String safe(String value) {
        if (value == null || value.isBlank()) {
            return "—";
        }
        return value.replace('\n', ' ').strip();
    }
}