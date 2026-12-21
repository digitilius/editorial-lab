// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.facts;

import com.digitilius.editoriallab.checks.exception.BlockSkipException;
import com.digitilius.editoriallab.checks.exception.CheckBlockException;
import com.digitilius.editoriallab.checks.llm.FactsInventoryClaim;
import com.digitilius.editoriallab.checks.llm.FactsInventoryLlmOutput;
import com.digitilius.editoriallab.checks.llm.FactsVerificationClaim;
import com.digitilius.editoriallab.checks.llm.FactsVerificationLlmOutput;
import com.digitilius.editoriallab.checks.llm.LlmCheckSupport;
import com.digitilius.editoriallab.checks.llm.LlmFingerprint;
import com.digitilius.editoriallab.checks.llm.LlmFindingDraftSupport;
import com.digitilius.editoriallab.checks.llm.LlmFindingDraftSupport.DropCounter;
import com.digitilius.editoriallab.checks.model.AnchorDraft;
import com.digitilius.editoriallab.checks.model.BlockDescriptor;
import com.digitilius.editoriallab.checks.model.BlockEngine;
import com.digitilius.editoriallab.checks.model.BlockResult;
import com.digitilius.editoriallab.checks.model.BlockScope;
import com.digitilius.editoriallab.checks.model.CheckInput;
import com.digitilius.editoriallab.checks.model.FindingDraft;
import com.digitilius.editoriallab.checks.model.SourceDocText;
import com.digitilius.editoriallab.checks.model.SourceRefDraft;
import com.digitilius.editoriallab.checks.model.TextBlock;
import com.digitilius.editoriallab.checks.spi.BlockContext;
import com.digitilius.editoriallab.checks.spi.CheckBlock;
import com.digitilius.editoriallab.entity.CheckType;
import com.digitilius.editoriallab.entity.ClaimStatus;
import com.digitilius.editoriallab.entity.FindingSeverity;
import com.digitilius.editoriallab.entity.FindingType;
import com.digitilius.editoriallab.entity.SourceKind;
import com.digitilius.editoriallab.llm.LlmResult;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

@Component("editlab_FactsSourcesCheckBlock")
@ConditionalOnProperty(
        prefix = "editorial-lab.checks.facts.sources",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = true)
public class FactsSourcesCheckBlock implements CheckBlock {

    private static final String PROMPT_INVENTORY = "check.facts_inventory";
    private static final String PROMPT_VERIFICATION = "check.facts_sources";
    private static final String SCHEMA_INVENTORY = "facts-inventory";
    private static final String SCHEMA_VERIFICATION = "facts-sources-verification";

    private static final String TITLE_LIKELY_FALSE = "Утверждение, скорее всего, неверно";
    private static final String TITLE_UNVERIFIED = "Не удалось подтвердить утверждение";
    private static final String DEFAULT_EXPL_LIKELY_FALSE =
            "Утверждение противоречит предоставленным источникам.";
    private static final String DEFAULT_EXPL_UNVERIFIED =
            "Не удалось подтвердить утверждение по предоставленным источникам.";
    private static final String DEFAULT_EXPL_MISSING_ANSWER_ROW =
            "Модель не вернула статус для этого утверждения.";

    private static final BlockDescriptor DESCRIPTOR = new BlockDescriptor(
            "facts.sources",
            CheckType.FACTS,
            BlockEngine.LLM,
            BlockScope.DOCUMENT,
            1,
            Set.of(PROMPT_INVENTORY, PROMPT_VERIFICATION),
            Duration.ofMinutes(5),
            false);

    private final LlmCheckSupport llmCheckSupport;
    private final ObjectMapper objectMapper;

    public FactsSourcesCheckBlock(LlmCheckSupport llmCheckSupport, ObjectMapper objectMapper) {
        this.llmCheckSupport = llmCheckSupport;
        this.objectMapper = objectMapper;
    }

    @Override
    public BlockDescriptor descriptor() {
        return DESCRIPTOR;
    }

    private record InventoriedClaim(String id, String blockId, String quote, String claim) {}

    @Override
    public BlockResult run(CheckInput input, BlockContext ctx) throws CheckBlockException {
        long started = System.nanoTime();

        if (!hasArticleText(input.blocks())) {
            throw new BlockSkipException(BlockSkipException.SKIPPED_NO_INPUT, "No article text blocks to analyze");
        }

        llmCheckSupport.ensureNotCancelled(ctx);
        Map<String, Object> inventoryVars = new LinkedHashMap<>();
        inventoryVars.put("blocks", buildBlocksVar(input));
        LlmResult<FactsInventoryLlmOutput> inventoryResult = llmCheckSupport.callStructured(
                ctx, PROMPT_INVENTORY, inventoryVars, FactsInventoryLlmOutput.class, SCHEMA_INVENTORY);

        Map<String, TextBlock> byId = LlmFindingDraftSupport.indexBlocks(input.blocks());
        DropCounter drops = new DropCounter();
        List<InventoriedClaim> inventoried = buildInventoried(inventoryResult, byId, drops);

        int llmCalls = 1;
        if (inventoried.isEmpty() || !hasUsableSources(input.sources())) {
            long ms = Math.max(0, (System.nanoTime() - started) / 1_000_000L);
            return inventoryOnlyResult(inventoried, llmCalls, ms, drops);
        }

        llmCheckSupport.ensureNotCancelled(ctx);
        Map<String, Object> verificationVars = new LinkedHashMap<>();
        verificationVars.put("claims", buildClaimsVar(inventoried));
        verificationVars.put("sources", buildSourcesVar(input.sources()));
        LlmResult<FactsVerificationLlmOutput> verificationResult = llmCheckSupport.callStructured(
                ctx,
                PROMPT_VERIFICATION,
                verificationVars,
                FactsVerificationLlmOutput.class,
                SCHEMA_VERIFICATION);
        llmCalls = 2;

        Map<UUID, SourceDocText> sourceById = indexUsableSources(input.sources());
        Set<UUID> knownSourceIds = new HashSet<>(sourceById.keySet());
        Set<String> inventoriedIds = new HashSet<>(inventoried.size());
        for (InventoriedClaim inv : inventoried) {
            inventoriedIds.add(inv.id());
        }
        Map<String, FactsVerificationClaim> answerById =
                indexVerificationAnswers(verificationResult, inventoriedIds, drops);

        List<FindingDraft> findings = new ArrayList<>();
        List<Map<String, Object>> reportClaims = new ArrayList<>();
        int confirmed = 0;
        int likelyFalse = 0;
        int unverified = 0;

        for (InventoriedClaim inv : inventoried) {
            FactsVerificationClaim ans = answerById.get(inv.id());
            String status;
            String explanation;
            String snippet;
            UUID cleanedSourceId;

            if (ans == null) {
                status = "unverified";
                explanation = DEFAULT_EXPL_MISSING_ANSWER_ROW;
                snippet = null;
                cleanedSourceId = null;
            } else {
                status = ans.status();
                explanation = resolveExplanation(status, ans.explanation());
                snippet = blankToNull(ans.snippet());
                cleanedSourceId = cleanSourceId(ans.sourceId(), knownSourceIds);
            }

            Map<String, Object> row = baseClaimRow(inv);
            row.put("status", status);
            putIfNonBlank(row, "sourceId", cleanedSourceId == null ? null : cleanedSourceId.toString());
            putIfNonBlank(row, "snippet", snippet);
            putIfNonBlank(row, "explanation", explanation);
            reportClaims.add(row);

            switch (status) {
                case "confirmed_source" -> confirmed++;
                case "likely_false" -> {
                    likelyFalse++;
                    findings.add(toFinding(inv, status, explanation, snippet, cleanedSourceId, sourceById, byId, drops));
                }
                case "unverified" -> {
                    unverified++;
                    findings.add(toFinding(inv, status, explanation, snippet, cleanedSourceId, sourceById, byId, drops));
                }
                default -> { // guarded in indexVerificationAnswers
                }
            }
        }

        long ms = Math.max(0, (System.nanoTime() - started) / 1_000_000L);
        Map<String, Object> report = new LinkedHashMap<>();
        report.put("claims", reportClaims);
        report.put("total", reportClaims.size());
        report.put("confirmed", confirmed);
        report.put("likelyFalse", likelyFalse);
        report.put("unverified", unverified);
        report.put("inventoryOnly", Boolean.FALSE);

        Map<String, Number> metrics = new LinkedHashMap<>();
        metrics.put("llmCalls", llmCalls);
        metrics.put("claims", inventoried.size());
        metrics.put("findings", findings.size());
        metrics.put("ms", ms);
        drops.mergeInto(metrics);

        return new BlockResult(findings, report, metrics);
    }

    private BlockResult inventoryOnlyResult(
            List<InventoriedClaim> inventoried, int llmCalls, long ms, DropCounter drops) {
        List<Map<String, Object>> reportClaims = new ArrayList<>(inventoried.size());
        for (InventoriedClaim inv : inventoried) {
            reportClaims.add(baseClaimRow(inv));
        }
        Map<String, Object> report = new LinkedHashMap<>();
        report.put("claims", reportClaims);
        report.put("total", reportClaims.size());
        report.put("confirmed", 0);
        report.put("likelyFalse", 0);
        report.put("unverified", 0);
        report.put("inventoryOnly", Boolean.TRUE);

        Map<String, Number> metrics = new LinkedHashMap<>();
        metrics.put("llmCalls", llmCalls);
        metrics.put("claims", inventoried.size());
        metrics.put("findings", 0);
        metrics.put("ms", ms);
        drops.mergeInto(metrics);

        return new BlockResult(List.of(), report, metrics);
    }

    private List<InventoriedClaim> buildInventoried(
            LlmResult<FactsInventoryLlmOutput> inventoryResult,
            Map<String, TextBlock> byId,
            DropCounter drops) {
        List<FactsInventoryClaim> raw = inventoryResult.value() == null
                        || inventoryResult.value().claims() == null
                ? List.of()
                : inventoryResult.value().claims();
        List<InventoriedClaim> inventoried = new ArrayList<>();
        int next = 1;
        for (FactsInventoryClaim rawClaim : raw) {
            String blockId = rawClaim.blockId();
            String quote = rawClaim.quote();
            String claim = rawClaim.claim();
            if (quote == null
                    || quote.isBlank()
                    || claim == null
                    || claim.isBlank()
                    || blockId == null
                    || blockId.isBlank()
                    || !byId.containsKey(blockId)) {
                drops.drop();
                continue;
            }
            inventoried.add(new InventoriedClaim("c" + next++, blockId, quote, claim));
        }
        return inventoried;
    }

    private static Map<String, FactsVerificationClaim> indexVerificationAnswers(
            LlmResult<FactsVerificationLlmOutput> verificationResult,
            Set<String> inventoriedIds,
            DropCounter drops) {
        List<FactsVerificationClaim> raw = verificationResult.value() == null
                        || verificationResult.value().claims() == null
                ? List.of()
                : verificationResult.value().claims();
        Map<String, FactsVerificationClaim> answerById = new HashMap<>();
        for (FactsVerificationClaim answer : raw) {
            String id = answer.id();
            if (id == null || id.isBlank()) {
                drops.drop();
                continue;
            }
            if (!inventoriedIds.contains(id)) {
                drops.drop();
                continue;
            }
            if (answerById.containsKey(id)) {
                drops.drop();
                continue;
            }
            String status = normalizeStatus(answer.status());
            if (status == null) {
                drops.drop();
                continue;
            }
            answerById.put(
                    id,
                    new FactsVerificationClaim(
                            id, status, answer.sourceId(), answer.snippet(), answer.explanation()));
        }
        return answerById;
    }

    private String buildBlocksVar(CheckInput input) throws CheckBlockException {
        try {
            List<Map<String, String>> payload = new ArrayList<>();
            for (TextBlock block : input.blocks()) {
                Map<String, String> row = new LinkedHashMap<>();
                row.put("blockId", block.blockId());
                String text = block.text();
                row.put("text", text == null ? "" : text);
                payload.add(row);
            }
            return objectMapper.writeValueAsString(payload);
        } catch (JacksonException e) {
            throw new CheckBlockException("Failed to serialize document blocks for LLM", e);
        }
    }

    private String buildClaimsVar(List<InventoriedClaim> inventoried) throws CheckBlockException {
        try {
            List<Map<String, String>> payload = new ArrayList<>(inventoried.size());
            for (InventoriedClaim inv : inventoried) {
                Map<String, String> row = new LinkedHashMap<>();
                row.put("id", inv.id());
                row.put("blockId", inv.blockId());
                row.put("quote", inv.quote());
                row.put("claim", inv.claim());
                payload.add(row);
            }
            return objectMapper.writeValueAsString(payload);
        } catch (JacksonException e) {
            throw new CheckBlockException("Failed to serialize claims for LLM", e);
        }
    }

    private String buildSourcesVar(List<SourceDocText> sources) throws CheckBlockException {
        try {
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
            throw new CheckBlockException("Failed to serialize sources for LLM", e);
        }
    }

    private static Map<UUID, SourceDocText> indexUsableSources(List<SourceDocText> sources) {
        Map<UUID, SourceDocText> byId = new HashMap<>();
        for (SourceDocText source : sources) {
            if (source != null
                    && source.sourceDocumentId() != null
                    && source.plainText() != null
                    && !source.plainText().isBlank()) {
                byId.put(source.sourceDocumentId(), source);
            }
        }
        return byId;
    }

    private static boolean hasUsableSources(List<SourceDocText> sources) {
        for (SourceDocText source : sources) {
            if (source != null && source.plainText() != null && !source.plainText().isBlank()) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasArticleText(List<TextBlock> blocks) {
        for (TextBlock block : blocks) {
            String text = block.text();
            if (text != null && !text.isBlank()) {
                return true;
            }
        }
        return false;
    }

    private static String normalizeStatus(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return switch (raw.trim().toLowerCase(Locale.ROOT)) {
            case "likely_false", "unverified", "confirmed_source" -> raw.trim().toLowerCase(Locale.ROOT);
            default -> null;
        };
    }

    private static Map<String, Object> baseClaimRow(InventoriedClaim inv) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", inv.id());
        row.put("blockId", inv.blockId());
        row.put("quote", inv.quote());
        row.put("claim", inv.claim());
        return row;
    }

    private static void putIfNonBlank(Map<String, Object> row, String key, String value) {
        if (value != null && !value.isBlank()) {
            row.put(key, value);
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    private static String resolveExplanation(String status, String modelExplanation) {
        if (modelExplanation != null && !modelExplanation.isBlank()) {
            return modelExplanation;
        }
        return switch (status) {
            case "likely_false" -> DEFAULT_EXPL_LIKELY_FALSE;
            case "unverified" -> DEFAULT_EXPL_UNVERIFIED;
            default -> DEFAULT_EXPL_UNVERIFIED;
        };
    }

    private static UUID cleanSourceId(String raw, Set<UUID> knownSourceIds) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            UUID parsed = UUID.fromString(raw.trim());
            return knownSourceIds.contains(parsed) ? parsed : null;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private FindingDraft toFinding(
            InventoriedClaim inv,
            String status,
            String explanation,
            String snippet,
            UUID sourceDocumentId,
            Map<UUID, SourceDocText> sourceById,
            Map<String, TextBlock> byId,
            DropCounter drops) {
        List<AnchorDraft> anchors = new ArrayList<>();
        LlmFindingDraftSupport.tryQuoteAnchor(inv.blockId(), inv.quote(), byId, drops).ifPresent(anchors::add);

        boolean isLikelyFalse = "likely_false".equals(status);
        FindingSeverity severity = isLikelyFalse ? FindingSeverity.MANDATORY : FindingSeverity.ADVISORY;
        String title = isLikelyFalse ? TITLE_LIKELY_FALSE : TITLE_UNVERIFIED;
        ClaimStatus claimStatus = isLikelyFalse ? ClaimStatus.LIKELY_FALSE : ClaimStatus.UNVERIFIED;

        List<SourceRefDraft> sources = List.of();
        if (sourceDocumentId != null) {
            SourceDocText doc = sourceById.get(sourceDocumentId);
            String titleFromSource = doc == null || doc.title() == null ? "" : doc.title();
            String snippetText = snippet == null ? "" : snippet;
            sources = List.of(new SourceRefDraft(
                    SourceKind.ARTICLE, null, titleFromSource, snippetText, sourceDocumentId));
        }

        return new FindingDraft(
                FindingType.FACT,
                severity,
                title,
                explanation,
                anchors,
                null,
                false,
                LlmFingerprint.build(DESCRIPTOR.id(), "fact", inv.quote()),
                claimStatus,
                null,
                sources);
    }
}