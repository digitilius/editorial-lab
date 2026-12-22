// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service.chat;

import com.digitilius.editoriallab.api.generated.model.Anchor;
import com.digitilius.editoriallab.api.generated.model.AnchorStatus;
import com.digitilius.editoriallab.api.generated.model.ProposedChange;
import com.digitilius.editoriallab.checks.anchor.AnchorResolver;
import com.digitilius.editoriallab.checks.anchor.ResolvedAnchor;
import com.digitilius.editoriallab.checks.llm.PlatformWriterSchemaLoader;
import com.digitilius.editoriallab.checks.model.AnchorDraft;
import com.digitilius.editoriallab.checks.model.TextBlock;
import com.digitilius.editoriallab.conversion.MarkdownPasteConverter;
import com.digitilius.editoriallab.document.DocumentProcessor;
import com.digitilius.editoriallab.document.DocumentTextIndex;
import com.digitilius.editoriallab.document.NormalizedDocument;
import com.digitilius.editoriallab.document.PastePlainTextConverter;
import com.digitilius.editoriallab.document.TextBlockSlice;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.AuthorKind;
import com.digitilius.editoriallab.entity.ChatMessage;
import com.digitilius.editoriallab.entity.Purpose;
import com.digitilius.editoriallab.entity.ProposalStatus;
import com.digitilius.editoriallab.entity.TextVersion;
import com.digitilius.editoriallab.llm.CallContext;
import com.digitilius.editoriallab.llm.JsonSchema;
import com.digitilius.editoriallab.llm.LlmException;
import com.digitilius.editoriallab.llm.LlmGateway;
import com.digitilius.editoriallab.llm.LlmRequest;
import com.digitilius.editoriallab.llm.LlmResult;
import io.jmix.core.DataManager;
import io.jmix.core.FetchPlan;
import jakarta.persistence.LockModeType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Service("editlab_ChatProposalService")
public class ChatProposalService {

    private static final Logger LOG = LoggerFactory.getLogger(ChatProposalService.class);
    private static final TypeReference<Map<String, Object>> REPLACEMENT_MAP = new TypeReference<>() {};

    private final DataManager dataManager;
    private final DocumentProcessor documentProcessor;
    private final ObjectMapper objectMapper;
    private final ChatJsonSupport chatJsonSupport;
    private final LlmGateway llmGateway;
    private final PlatformWriterSchemaLoader schemaLoader;
    private final MarkdownPasteConverter markdownPasteConverter;
    private final ChatFixFindingsSupport fixFindingsSupport;

    public ChatProposalService(
            DataManager dataManager,
            DocumentProcessor documentProcessor,
            ObjectMapper objectMapper,
            ChatJsonSupport chatJsonSupport,
            LlmGateway llmGateway,
            PlatformWriterSchemaLoader schemaLoader,
            MarkdownPasteConverter markdownPasteConverter,
            ChatFixFindingsSupport fixFindingsSupport) {
        this.dataManager = dataManager;
        this.documentProcessor = documentProcessor;
        this.objectMapper = objectMapper;
        this.chatJsonSupport = chatJsonSupport;
        this.llmGateway = llmGateway;
        this.schemaLoader = schemaLoader;
        this.markdownPasteConverter = markdownPasteConverter;
        this.fixFindingsSupport = fixFindingsSupport;
    }

    void runPostStep(ChatPostStepContext ctx) {
        if (ctx.streamError() || ctx.cancelled() || ctx.interrupted()) {
            return;
        }
        try {
            List<String> humanBlockRefs =
                    chatJsonSupport.readStringList(ctx.humanMessage().getBlockRefs());
            List<UUID> humanFindingRefs =
                    chatJsonSupport.readUuidList(ctx.humanMessage().getFindingRefs());
            Optional<ProposedChange> built = Optional.empty();

            if (ctx.parsedStructuredResponse() != null) {
                Article article = reloadArticle(ctx.article().getId());
                built = rawFromStructured(ctx.parsedStructuredResponse())
                        .flatMap(raw -> buildProposedChange(article, raw, humanBlockRefs, false));
            } else if (!humanFindingRefs.isEmpty()) {
                Article article = reloadArticle(ctx.article().getId());
                if (hasIndexableDraft(article)) {
                    Optional<ChatFixFindingsSupport.FixFindingsBundle> bundle =
                            fixFindingsSupport.resolveForPostStep(article, humanFindingRefs);
                    if (bundle.isPresent()) {
                        built = proposalFromFixFindings(ctx, article, bundle.get(), humanBlockRefs);
                    }
                }
            } else if (!humanBlockRefs.isEmpty()) {
                Article article = reloadArticle(ctx.article().getId());
                if (hasIndexableDraft(article) && intersectsDraft(article, humanBlockRefs)) {
                    built = proposalFromRewrite(ctx, article, humanBlockRefs);
                }
            }

            if (built.isEmpty()) {
                return;
            }

            persistOpenProposal(ctx, built.get());
        } catch (Exception failure) {
            LOG.warn(
                    "event=chatProposalPostStepFailed articleId={} agentMessageId={}",
                    ctx.article().getId(),
                    ctx.agentMessage().getId());
        }
    }

    @Transactional
    public ChatMessage decideProposal(UUID messageId, boolean accept) {
        ChatMessage message = dataManager
                .load(ChatMessage.class)
                .id(messageId)
                .lockMode(LockModeType.PESSIMISTIC_WRITE)
                .optional()
                .orElseThrow(() -> new ChatMessageNotFoundException(messageId));

        ensureDecideAllowed(message);
        message.setProposalStatus(accept ? ProposalStatus.ACCEPTED : ProposalStatus.REJECTED);
        return dataManager.save(message);
    }

    Optional<ProposedChange> buildProposedChange(
            Article article,
            RawChange raw,
            List<String> humanBlockRefs,
            boolean requireBlockRefMatch) {
        Map<String, TextBlock> blocksById = indexWorkingDraftBlocks(article);
        if (blocksById.isEmpty()) {
            return Optional.empty();
        }

        Optional<ResolvedAnchor> resolved = AnchorResolver.resolveByQuoteExact(
                new AnchorDraft.ByQuote(raw.blockId(), raw.quote()), blocksById);
        if (resolved.isEmpty()) {
            LOG.debug(
                    "event=chatProposalDropped articleId={} reason=anchorMiss blockId={}",
                    article.getId(),
                    raw.blockId());
            return Optional.empty();
        }
        if (requireBlockRefMatch) {
            Set<String> allowed = new HashSet<>(humanBlockRefs);
            if (!allowed.contains(resolved.get().blockId())) {
                LOG.debug(
                        "event=chatProposalDropped articleId={} reason=blockRefMismatch blockId={}",
                        article.getId(),
                        resolved.get().blockId());
                return Optional.empty();
            }
        }

        Optional<Map<String, Object>> replacement = buildReplacementDoc(raw.replacement());
        if (replacement.isEmpty()) {
            return Optional.empty();
        }

        UUID versionId = anchorVersionId(article);
        ResolvedAnchor anchor = resolved.get();
        Anchor apiAnchor = new Anchor(
                versionId,
                anchor.blockId(),
                anchor.startOffset(),
                anchor.endOffset(),
                anchor.quote(),
                AnchorStatus.EXACT);
        if (anchor.prefix() != null) {
            apiAnchor.setPrefix(anchor.prefix());
        }
        if (anchor.suffix() != null) {
            apiAnchor.setSuffix(anchor.suffix());
        }

        return Optional.of(new ProposedChange(List.of(apiAnchor), replacement.get()));
    }

    static void ensureDecideAllowed(ChatMessage message) {
        if (message.getAuthorKind() != AuthorKind.AGENT) {
            throw new ChatProposalConflictException("Message is not an agent reply");
        }
        if (message.getProposalStatus() != ProposalStatus.OPEN) {
            throw new ChatProposalConflictException("Proposal is not open");
        }
        String payload = message.getProposedChange();
        if (payload == null || payload.isBlank()) {
            throw new ChatProposalConflictException("Proposal payload is missing");
        }
    }

    private void persistOpenProposal(ChatPostStepContext ctx, ProposedChange proposal) throws JacksonException {
        ChatMessage agent = ctx.agentMessage();
        agent.setProposedChange(objectMapper.writeValueAsString(proposal));
        agent.setProposalStatus(ProposalStatus.OPEN);
        dataManager.save(agent);
    }

    private Optional<RawChange> rawFromStructured(JsonNode parsed) {
        JsonNode node = parsed.get("proposedChange");
        if (node == null || node.isNull() || !node.isObject()) {
            return Optional.empty();
        }
        return parseRawChange(node);
    }

    private Optional<ProposedChange> proposalFromRewrite(
            ChatPostStepContext ctx, Article article, List<String> humanBlockRefs) throws LlmException {
        Map<String, TextBlock> blocksById = indexWorkingDraftBlocks(article);
        if (blocksById.isEmpty()) {
            return Optional.empty();
        }

        Map<String, Object> vars = new HashMap<>();
        vars.put("instruction", ctx.humanMessage().getText() == null ? "" : ctx.humanMessage().getText());
        vars.put("blocks", blocksVar(blocksById, humanBlockRefs));
        vars.put("selection", selectionVar(blocksById, humanBlockRefs));

        JsonSchema schema = schemaLoader.load("writer-block-edits");
        LlmRequest<JsonNode> req = new LlmRequest<>(
                "writer.rewrite",
                vars,
                List.of(),
                JsonNode.class,
                schema,
                null,
                null);

        UUID articleId = article.getId();
        UUID agentMessageId = ctx.agentMessage().getId();
        CallContext callContext = new CallContext(
                ctx.office().getId(),
                articleId,
                null,
                null,
                ctx.membershipId(),
                Purpose.CHAT,
                "chat-rewrite-" + articleId + "-" + agentMessageId);

        LlmResult<JsonNode> result = llmGateway.call(callContext, req);
        Set<String> allowed = new HashSet<>(humanBlockRefs);
        return firstValidProposal(article, result.value(), allowed, true);
    }

    private Optional<ProposedChange> proposalFromFixFindings(
            ChatPostStepContext ctx,
            Article article,
            ChatFixFindingsSupport.FixFindingsBundle bundle,
            List<String> humanBlockRefs)
            throws LlmException {
        Map<String, TextBlock> blocksById = indexWorkingDraftBlocks(article);
        if (blocksById.isEmpty()) {
            return Optional.empty();
        }

        List<String> blockIdsForVars = orderedBlockIdsForFixFindings(blocksById, bundle, humanBlockRefs);

        Map<String, Object> vars = new HashMap<>();
        vars.put("findings", fixFindingsSupport.findingsJson(bundle));
        vars.put("blocks", blocksVar(blocksById, blockIdsForVars));

        JsonSchema schema = schemaLoader.load("writer-block-edits");
        LlmRequest<JsonNode> req = new LlmRequest<>(
                "writer.fix_findings",
                vars,
                List.of(),
                JsonNode.class,
                schema,
                null,
                null);

        UUID articleId = article.getId();
        UUID agentMessageId = ctx.agentMessage().getId();
        CallContext callContext = new CallContext(
                ctx.office().getId(),
                articleId,
                null,
                null,
                ctx.membershipId(),
                Purpose.CHAT,
                "chat-fix-findings-" + articleId + "-" + agentMessageId);

        LlmResult<JsonNode> result = llmGateway.call(callContext, req);
        Set<String> allowed = new HashSet<>(bundle.anchorBlockIds());
        allowed.addAll(humanBlockRefs);
        return firstValidProposal(article, result.value(), allowed, true);
    }

    private static List<String> orderedBlockIdsForFixFindings(
            Map<String, TextBlock> blocksById,
            ChatFixFindingsSupport.FixFindingsBundle bundle,
            List<String> humanBlockRefs) {
        LinkedHashSet<String> ordered = new LinkedHashSet<>();
        for (String blockId : bundle.anchorBlockIds()) {
            if (blocksById.containsKey(blockId)) {
                ordered.add(blockId);
            }
        }
        for (String blockId : humanBlockRefs) {
            if (blocksById.containsKey(blockId)) {
                ordered.add(blockId);
            }
        }
        return List.copyOf(ordered);
    }

    private Optional<ProposedChange> firstValidProposal(
            Article article,
            @Nullable JsonNode root,
            Set<String> allowedBlockIds,
            boolean requireAllowedBlockMatch) {
        if (root == null || !root.isObject()) {
            return Optional.empty();
        }
        JsonNode changes = root.get("changes");
        if (changes == null || !changes.isArray()) {
            return Optional.empty();
        }
        List<String> allowedList = List.copyOf(allowedBlockIds);
        for (JsonNode entry : changes) {
            Optional<RawChange> parsed = parseRawChange(entry);
            if (parsed.isEmpty()) {
                continue;
            }
            Optional<ProposedChange> built = buildProposedChange(
                    article, parsed.get(), allowedList, requireAllowedBlockMatch);
            if (built.isPresent()) {
                return built;
            }
        }
        return Optional.empty();
    }

    private Optional<RawChange> parseRawChange(JsonNode node) {
        if (node == null || !node.isObject()) {
            return Optional.empty();
        }
        JsonNode blockIdNode = node.get("blockId");
        JsonNode quoteNode = node.get("quote");
        JsonNode replacementNode = node.get("replacement");
        if (blockIdNode == null || quoteNode == null || replacementNode == null) {
            return Optional.empty();
        }
        if (!blockIdNode.isString() || !quoteNode.isString()) {
            return Optional.empty();
        }
        String blockId = blockIdNode.asString();
        String quote = quoteNode.asString();
        if (blockId.isBlank()) {
            return Optional.empty();
        }
        String replacement = replacementNode.isNull() ? "" : replacementNode.asString("");
        return Optional.of(new RawChange(blockId, quote, replacement));
    }

    private String blocksVar(Map<String, TextBlock> blocksById, List<String> humanBlockRefs) {
        List<Map<String, String>> rows = new ArrayList<>();
        for (String blockId : humanBlockRefs) {
            TextBlock block = blocksById.get(blockId);
            if (block == null) {
                continue;
            }
            Map<String, String> row = new LinkedHashMap<>();
            row.put("blockId", block.blockId());
            row.put("text", block.text() == null ? "" : block.text());
            rows.add(row);
        }
        try {
            return objectMapper.writeValueAsString(rows);
        } catch (JacksonException e) {
            return "[]";
        }
    }

    private String selectionVar(Map<String, TextBlock> blocksById, List<String> humanBlockRefs) {
        List<Map<String, String>> rows = new ArrayList<>();
        for (String blockId : humanBlockRefs) {
            TextBlock block = blocksById.get(blockId);
            if (block == null) {
                continue;
            }
            Map<String, String> row = new LinkedHashMap<>();
            row.put("blockId", block.blockId());
            row.put("quote", block.text() == null ? "" : block.text());
            rows.add(row);
        }
        try {
            return objectMapper.writeValueAsString(rows);
        } catch (JacksonException e) {
            return "[]";
        }
    }

    private Optional<Map<String, Object>> buildReplacementDoc(String replacementText) {
        String raw = replacementText == null ? "" : replacementText;
        String documentJson;
        if (raw.isBlank()) {
            documentJson = PastePlainTextConverter.emptyDocumentJson(objectMapper);
        } else {
            try {
                documentJson = markdownPasteConverter.toDocumentJson(raw);
            } catch (RuntimeException markdownFailure) {
                documentJson = PastePlainTextConverter.fromPlainText(objectMapper, raw);
            }
        }
        try {
            NormalizedDocument normalized = documentProcessor.normalize(documentJson);
            return Optional.of(objectMapper.convertValue(normalized.document(), REPLACEMENT_MAP));
        } catch (RuntimeException normalizeFailure) {
            LOG.warn("event=chatProposalDropped reason=replacementNormalizeFailed");
            return Optional.empty();
        }
    }

    private Map<String, TextBlock> indexWorkingDraftBlocks(Article article) {
        String draft = article.getWorkingDraft();
        if (draft == null || draft.isBlank()) {
            return Map.of();
        }
        try {
            DocumentTextIndex index = documentProcessor.indexCommittedDocument(draft);
            Map<String, TextBlock> blocksById = new HashMap<>();
            for (TextBlockSlice slice : index.blocks()) {
                blocksById.put(slice.blockId(), new TextBlock(slice.blockId(), slice.type(), slice.text()));
            }
            return blocksById;
        } catch (RuntimeException e) {
            return Map.of();
        }
    }

    private static boolean hasIndexableDraft(Article article) {
        String draft = article.getWorkingDraft();
        return draft != null && !draft.isBlank();
    }

    private boolean intersectsDraft(Article article, List<String> humanBlockRefs) {
        Map<String, TextBlock> blocksById = indexWorkingDraftBlocks(article);
        return humanBlockRefs.stream().anyMatch(blocksById::containsKey);
    }

    private Article reloadArticle(UUID articleId) {
        return dataManager.load(Article.class).id(articleId).fetchPlan(fp -> fp.addFetchPlan(FetchPlan.BASE).add("currentVersion", FetchPlan.INSTANCE_NAME)).one();
    }

    /**
     * {@code versionId} on API anchors: committed {@link TextVersion} when present; otherwise the article id
     * as a stable sentinel for the working draft before the first commit.
     */
    private static UUID anchorVersionId(Article article) {
        TextVersion current = article.getCurrentVersion();
        if (current != null && current.getId() != null) {
            return current.getId();
        }
        return article.getId();
    }

    record RawChange(String blockId, String quote, String replacement) {}
}