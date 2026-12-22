// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service.chat;

import com.digitilius.editoriallab.checks.input.SourceDocTextProvider;
import com.digitilius.editoriallab.checks.model.SourceDocText;
import com.digitilius.editoriallab.document.DocumentProcessor;
import com.digitilius.editoriallab.document.DocumentTextIndex;
import com.digitilius.editoriallab.document.TextBlockSlice;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.AuthorKind;
import com.digitilius.editoriallab.entity.ChatMessage;
import com.digitilius.editoriallab.llm.ChatTurn;
import com.digitilius.editoriallab.llm.LlmRequest;
import com.digitilius.editoriallab.service.OutlineState;
import com.digitilius.editoriallab.service.OutlineService;
import io.jmix.core.DataManager;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Component("editlab_ChatContextBuilder")
public class ChatContextBuilder {

    private static final int MAX_DRAFT_BLOCKS = 200;
    private static final int MAX_BLOCK_TEXT_CHARS = 4_000;
    private static final String CHAT_PROMPT_SUFFIX =
            "Важно: отвечай автору обычным текстом по-русски (допустим простой markdown), "
                    + "НЕ возвращай JSON-объект и не используй markdown-ограждения. "
                    + "Инструкция выше про JSON-ответ в этом ходе не применяется. "
                    + "Структурированные правки будут запрошены отдельно.";

    private final DataManager dataManager;
    private final ObjectMapper objectMapper;
    private final OutlineService outlineService;
    private final DocumentProcessor documentProcessor;
    private final SourceDocTextProvider sourceDocTextProvider;
    private final ChatHistoryTrimmer historyTrimmer;
    private final ChatProperties chatProperties;

    public ChatContextBuilder(
            DataManager dataManager,
            ObjectMapper objectMapper,
            OutlineService outlineService,
            DocumentProcessor documentProcessor,
            SourceDocTextProvider sourceDocTextProvider,
            ChatHistoryTrimmer historyTrimmer,
            ChatProperties chatProperties) {
        this.dataManager = dataManager;
        this.objectMapper = objectMapper;
        this.outlineService = outlineService;
        this.documentProcessor = documentProcessor;
        this.sourceDocTextProvider = sourceDocTextProvider;
        this.historyTrimmer = historyTrimmer;
        this.chatProperties = chatProperties;
    }

    public BuiltChatRequest build(Article article, ChatMessage currentHuman) {
        List<ChatMessage> persisted = dataManager.load(ChatMessage.class)
                .query("select m from editlab_ChatMessage m where m.article.id = :articleId order by m.at asc, m.id asc")
                .parameter("articleId", article.getId())
                .list();

        List<ChatTurn> priorTurns = new ArrayList<>();
        for (ChatMessage row : persisted) {
            if (row.getId().equals(currentHuman.getId())) {
                continue;
            }
            if (row.getAuthorKind() == AuthorKind.AGENT && (row.getText() == null || row.getText().isEmpty())) {
                continue;
            }
            String role = row.getAuthorKind() == AuthorKind.HUMAN ? "user" : "assistant";
            priorTurns.add(new ChatTurn(role, row.getText() == null ? "" : row.getText()));
        }
        List<ChatTurn> trimmed = historyTrimmer.trim(priorTurns);

        Map<String, Object> vars = new HashMap<>();
        vars.put("context", buildContextJson(article));
        vars.put("sources", buildSourcesJson(article));
        vars.put("history", ChatHistoryTrimmer.formatHistoryVar(trimmed));

        LlmRequest<String> request = new LlmRequest<>(
                "chat",
                vars,
                trimmed,
                String.class,
                null,
                null,
                null,
                CHAT_PROMPT_SUFFIX);
        return new BuiltChatRequest(request, trimmed);
    }

    public record BuiltChatRequest(LlmRequest<String> request, List<ChatTurn> historyTurns) {}

    private String buildContextJson(Article article) {
        try {
            ObjectNode root = objectMapper.createObjectNode();
            root.put("title", article.getTitle() == null ? "" : article.getTitle());
            root.put("requirements", article.getRequirementsText() == null ? "" : article.getRequirementsText());

            ObjectNode outlineNode = objectMapper.createObjectNode();
            OutlineState outline = outlineService.getForArticle(article.getId()).orElse(null);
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
            root.set("outline", outlineNode);

            ObjectNode draftNode = objectMapper.createObjectNode();
            int draftRevision = article.getDraftRevision() == null ? 0 : article.getDraftRevision();
            draftNode.put("revision", draftRevision);
            draftNode.set("blocks", buildDraftBlocks(article));
            root.set("draft", draftNode);

            String json = objectMapper.writeValueAsString(root);
            return capContext(json);
        } catch (JacksonException e) {
            throw new IllegalStateException("Failed to build chat context JSON", e);
        }
    }

    private ArrayNode buildDraftBlocks(Article article) {
        ArrayNode blocks = objectMapper.createArrayNode();
        String draft = article.getWorkingDraft();
        if (draft == null || draft.isBlank()) {
            return blocks;
        }
        try {
            DocumentTextIndex index = documentProcessor.indexCommittedDocument(draft);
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
        } catch (RuntimeException ignored) {
            // empty draft blocks on parse errors
        }
        return blocks;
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

    private String buildSourcesJson(Article article) {
        try {
            List<SourceDocText> sources = sourceDocTextProvider.textsForArticle(article.getId(), null);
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
            throw new IllegalStateException("Failed to build chat sources JSON", e);
        }
    }

    private String capContext(String json) {
        int limit = chatProperties.getContextMaxChars();
        if (json.length() <= limit) {
            return json;
        }
        return json.substring(0, limit);
    }
}