// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service.writer;

import com.digitilius.editoriallab.checks.input.SourceDocTextProvider;
import com.digitilius.editoriallab.checks.llm.PlatformWriterSchemaLoader;
import com.digitilius.editoriallab.checks.model.SourceDocText;
import com.digitilius.editoriallab.document.DocumentProcessor;
import com.digitilius.editoriallab.document.DocumentTextIndex;
import com.digitilius.editoriallab.document.TextBlockSlice;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.llm.JsonSchema;
import com.digitilius.editoriallab.llm.LlmRequest;
import com.digitilius.editoriallab.service.OfficeStyleguideService;
import com.digitilius.editoriallab.service.OutlineService;
import com.digitilius.editoriallab.service.OutlineState;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Component("editlab_WriterDraftContextBuilder")
public class WriterDraftContextBuilder {

    static final int MAX_DRAFT_BLOCKS = 200;
    static final int MAX_BLOCK_TEXT_CHARS = 4_000;

    private final ObjectMapper objectMapper;
    private final OutlineService outlineService;
    private final SourceDocTextProvider sourceDocTextProvider;
    private final PlatformWriterSchemaLoader schemaLoader;
    private final DocumentProcessor documentProcessor;
    private final OfficeStyleguideService officeStyleguideService;

    public WriterDraftContextBuilder(
            ObjectMapper objectMapper,
            OutlineService outlineService,
            SourceDocTextProvider sourceDocTextProvider,
            PlatformWriterSchemaLoader schemaLoader,
            DocumentProcessor documentProcessor,
            OfficeStyleguideService officeStyleguideService) {
        this.objectMapper = objectMapper;
        this.outlineService = outlineService;
        this.sourceDocTextProvider = sourceDocTextProvider;
        this.schemaLoader = schemaLoader;
        this.documentProcessor = documentProcessor;
        this.officeStyleguideService = officeStyleguideService;
    }

    public LlmRequest<JsonNode> buildDraftRequest(UUID articleId, UUID officeId) {
        Map<String, Object> vars = new HashMap<>();
        vars.put("outline", buildOutlineJson(articleId));
        vars.put("sources", buildSourcesJson(articleId));
        vars.put("style", styleVar(officeId));
        JsonSchema schema = schemaLoader.load("writer-draft");
        return new LlmRequest<>("writer.draft", vars, List.of(), JsonNode.class, schema, null, null);
    }

    public LlmRequest<JsonNode> buildDestampRequest(JsonNode normalizedDocRoot, UUID officeId) {
        Map<String, Object> vars = new HashMap<>();
        vars.put("blocks", buildBlocksJson(normalizedDocRoot));
        vars.put("style", styleVar(officeId));
        JsonSchema schema = schemaLoader.load("writer-block-edits");
        return new LlmRequest<>("writer.destamp", vars, List.of(), JsonNode.class, schema, null, null);
    }

    private String styleVar(UUID officeId) {
        if (officeId == null) {
            return "";
        }
        return officeStyleguideService.renderPromptBlock(officeId);
    }

    public String buildOutlineJson(UUID articleId) {
        try {
            ObjectNode outlineNode = objectMapper.createObjectNode();
            OutlineState outline = outlineService.getForArticle(articleId).orElse(null);
            if (outline != null) {
                outlineNode.put("revision", outline.revision());
                if (outline.thesis() != null) {
                    outlineNode.put("thesis", outline.thesis());
                }
                if (outline.angle() != null) {
                    outlineNode.put("angle", outline.angle());
                }
                outlineNode.set("items", outlineItemsToJson(outline.items()));
            } else {
                outlineNode.put("revision", 0);
                outlineNode.set("items", objectMapper.createArrayNode());
            }
            return objectMapper.writeValueAsString(outlineNode);
        } catch (JacksonException e) {
            throw new IllegalStateException("Failed to build writer draft outline JSON", e);
        }
    }

    public String buildSourcesJson(UUID articleId) {
        try {
            List<SourceDocText> sources = sourceDocTextProvider.textsForArticle(articleId, null);
            List<Map<String, String>> payload = new ArrayList<>();
            for (SourceDocText source : sources) {
                if (source == null || source.plainText() == null || source.plainText().isBlank()) {
                    continue;
                }
                Map<String, String> row = new LinkedHashMap<>();
                row.put("id", source.sourceDocumentId().toString());
                row.put("title", source.title() == null ? "" : source.title());
                row.put("text", source.plainText().trim());
                payload.add(row);
            }
            return objectMapper.writeValueAsString(payload);
        } catch (JacksonException e) {
            throw new IllegalStateException("Failed to build writer draft sources JSON", e);
        }
    }

    public boolean hasNonBlankSource(UUID articleId) {
        List<SourceDocText> sources = sourceDocTextProvider.textsForArticle(articleId, null);
        for (SourceDocText source : sources) {
            if (source != null && source.plainText() != null && !source.plainText().isBlank()) {
                return true;
            }
        }
        return false;
    }

    public boolean hasOutlineItems(UUID articleId) {
        return outlineService.getForArticle(articleId)
                .map(o -> o.items() != null && !o.items().isEmpty())
                .orElse(false);
    }

    private String buildBlocksJson(JsonNode normalizedDocRoot) {
        try {
            DocumentTextIndex index = documentProcessor.indexCommittedDocument(normalizedDocRoot);
            ArrayNode blocks = objectMapper.createArrayNode();
            List<TextBlockSlice> slices = index.blocks();
            int from = Math.max(0, slices.size() - MAX_DRAFT_BLOCKS);
            for (int i = from; i < slices.size(); i++) {
                TextBlockSlice slice = slices.get(i);
                ObjectNode row = objectMapper.createObjectNode();
                row.put("blockId", slice.blockId());
                String text = slice.text() == null ? "" : slice.text();
                if (text.length() > MAX_BLOCK_TEXT_CHARS) {
                    text = text.substring(0, MAX_BLOCK_TEXT_CHARS);
                }
                row.put("text", text);
                blocks.add(row);
            }
            return objectMapper.writeValueAsString(blocks);
        } catch (JacksonException e) {
            throw new IllegalStateException("Failed to build writer destamp blocks JSON", e);
        }
    }

    private ArrayNode outlineItemsToJson(List<OutlineState.StoredOutlineItem> items) {
        ArrayNode array = objectMapper.createArrayNode();
        if (items == null) {
            return array;
        }
        for (OutlineState.StoredOutlineItem item : items) {
            array.add(outlineItemNode(item));
        }
        return array;
    }

    private ObjectNode outlineItemNode(OutlineState.StoredOutlineItem item) {
        ObjectNode node = objectMapper.createObjectNode();
        node.put("id", item.id());
        node.put("text", item.text());
        if (item.sourceRefs() != null && !item.sourceRefs().isEmpty()) {
            ArrayNode refs = objectMapper.createArrayNode();
            item.sourceRefs().forEach(refs::add);
            node.set("sourceRefs", refs);
        }
        if (item.children() != null && !item.children().isEmpty()) {
            ArrayNode children = objectMapper.createArrayNode();
            for (OutlineState.StoredOutlineItem child : item.children()) {
                children.add(outlineItemNode(child));
            }
            node.set("children", children);
        }
        return node;
    }
}