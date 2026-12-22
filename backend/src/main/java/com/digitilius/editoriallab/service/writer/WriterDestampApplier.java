// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service.writer;

import com.digitilius.editoriallab.checks.anchor.AnchorResolver;
import com.digitilius.editoriallab.checks.anchor.ResolvedAnchor;
import com.digitilius.editoriallab.checks.model.AnchorDraft;
import com.digitilius.editoriallab.checks.model.TextBlock;
import com.digitilius.editoriallab.document.DocumentProcessor;
import com.digitilius.editoriallab.document.DocumentTextIndex;
import com.digitilius.editoriallab.document.InlineTextQuoteReplacer;
import com.digitilius.editoriallab.document.TextBlockSlice;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Component("editlab_WriterDestampApplier")
public class WriterDestampApplier {

    private static final Logger LOG = LoggerFactory.getLogger(WriterDestampApplier.class);

    private final DocumentProcessor documentProcessor;
    private final ObjectMapper objectMapper;

    public WriterDestampApplier(DocumentProcessor documentProcessor, ObjectMapper objectMapper) {
        this.documentProcessor = documentProcessor;
        this.objectMapper = objectMapper;
    }

    /**
     * Applies destamp changes in order, re-resolving anchors after each applied edit.
     */
    public JsonNode applyChanges(JsonNode docRoot, JsonNode destampResponse) {
        ObjectNode working = (ObjectNode) docRoot.deepCopy();
        JsonNode changesNode = destampResponse == null ? null : destampResponse.get("changes");
        if (changesNode == null || !changesNode.isArray()) {
            return working;
        }
        for (JsonNode change : changesNode) {
            if (change == null || !change.isObject()) {
                continue;
            }
            String blockId = change.path("blockId").asString(null);
            String quote = change.path("quote").asString(null);
            String replacement = change.has("replacement") && !change.get("replacement").isNull()
                    ? change.get("replacement").asString("")
                    : "";
            if (blockId == null || blockId.isBlank() || quote == null || quote.isEmpty()) {
                continue;
            }
            Map<String, TextBlock> blocksById = indexBlocks(working);
            Optional<ResolvedAnchor> resolved = AnchorResolver.resolveByQuoteExact(
                    new AnchorDraft.ByQuote(blockId, quote), blocksById);
            if (resolved.isEmpty()) {
                LOG.debug("event=writerDestampSkipped reason=anchorMiss blockId={}", blockId);
                continue;
            }
            ObjectNode blockNode = findTopLevelBlock(working, resolved.get().blockId());
            if (blockNode == null) {
                continue;
            }
            boolean applied = InlineTextQuoteReplacer.replaceInBlock(
                    blockNode,
                    resolved.get().startOffset(),
                    resolved.get().endOffset(),
                    replacement);
            if (!applied) {
                LOG.debug("event=writerDestampSkipped reason=applyFailed blockId={}", blockId);
            }
        }
        return working;
    }

    public List<DraftChange> parseChanges(JsonNode destampResponse) {
        List<DraftChange> changes = new ArrayList<>();
        if (destampResponse == null || !destampResponse.isObject()) {
            return changes;
        }
        JsonNode changesNode = destampResponse.get("changes");
        if (changesNode == null || !changesNode.isArray()) {
            return changes;
        }
        for (JsonNode change : changesNode) {
            if (change == null || !change.isObject()) {
                continue;
            }
            changes.add(new DraftChange(
                    change.path("blockId").asString(null),
                    change.path("quote").asString(null),
                    change.has("replacement") && !change.get("replacement").isNull()
                            ? change.get("replacement").asString("")
                            : ""));
        }
        return changes;
    }

    DocumentTextIndex indexForDoc(JsonNode docRoot) {
        return documentProcessor.indexCommittedDocument(docRoot);
    }

    private Map<String, TextBlock> indexBlocks(JsonNode docRoot) {
        DocumentTextIndex index = documentProcessor.indexCommittedDocument(docRoot);
        Map<String, TextBlock> map = new LinkedHashMap<>();
        for (TextBlockSlice slice : index.blocks()) {
            map.put(slice.blockId(), new TextBlock(slice.blockId(), slice.type(), slice.text()));
        }
        return map;
    }

    private ObjectNode findTopLevelBlock(ObjectNode docRoot, String blockId) {
        JsonNode content = docRoot.get("content");
        if (content == null || !content.isArray()) {
            return null;
        }
        for (JsonNode block : content) {
            if (!block.isObject()) {
                continue;
            }
            JsonNode attrs = block.get("attrs");
            if (attrs != null && attrs.isObject()) {
                JsonNode id = attrs.get("blockId");
                if (id != null && blockId.equals(id.asString())) {
                    return (ObjectNode) block;
                }
            }
        }
        return null;
    }

    public record DraftChange(String blockId, String quote, String replacement) {}
}