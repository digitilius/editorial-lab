// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.style;

import com.digitilius.editoriallab.checks.exception.BlockSkipException;
import com.digitilius.editoriallab.checks.exception.CheckBlockException;
import com.digitilius.editoriallab.checks.llm.LlmCheckSupport;
import com.digitilius.editoriallab.checks.llm.LlmFindingDraftSupport;
import com.digitilius.editoriallab.checks.llm.LlmFindingDraftSupport.DropCounter;
import com.digitilius.editoriallab.checks.llm.StyleStampItem;
import com.digitilius.editoriallab.checks.llm.StyleStampsLlmOutput;
import com.digitilius.editoriallab.checks.model.BlockDescriptor;
import com.digitilius.editoriallab.checks.model.BlockEngine;
import com.digitilius.editoriallab.checks.model.BlockResult;
import com.digitilius.editoriallab.checks.model.BlockScope;
import com.digitilius.editoriallab.checks.model.CheckInput;
import com.digitilius.editoriallab.checks.model.FindingDraft;
import com.digitilius.editoriallab.checks.model.TextBlock;
import com.digitilius.editoriallab.checks.spi.BlockContext;
import com.digitilius.editoriallab.checks.spi.CheckBlock;
import com.digitilius.editoriallab.entity.CheckType;
import com.digitilius.editoriallab.llm.LlmResult;
import com.digitilius.editoriallab.service.OfficeStyleguideService;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

@Component("editlab_StyleStampsCheckBlock")
@ConditionalOnProperty(
        prefix = "editorial-lab.checks.style.stamps",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = true)
public class StyleStampsCheckBlock implements CheckBlock {

    private static final Locale LOCALE_RU = Locale.forLanguageTag("ru");
    private static final String PROMPT_CODE = "check.style_stamps";

    private static final BlockDescriptor DESCRIPTOR = new BlockDescriptor(
            "style.stamps",
            CheckType.STYLE,
            BlockEngine.HYBRID,
            BlockScope.BLOCK,
            1,
            Set.of(PROMPT_CODE),
            Duration.ofMinutes(5),
            false);

    private final StyleStampsProperties properties;
    private final StyleStampsCatalog catalog;
    private final LlmCheckSupport llmCheckSupport;
    private final OfficeStyleguideService officeStyleguideService;
    private final ObjectMapper objectMapper;

    public StyleStampsCheckBlock(
            StyleStampsProperties properties,
            StyleStampsCatalog catalog,
            LlmCheckSupport llmCheckSupport,
            OfficeStyleguideService officeStyleguideService,
            ObjectMapper objectMapper) {
        this.properties = properties;
        this.catalog = catalog;
        this.llmCheckSupport = llmCheckSupport;
        this.officeStyleguideService = officeStyleguideService;
        this.objectMapper = objectMapper;
    }

    @Override
    public BlockDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public BlockResult run(CheckInput input, BlockContext ctx) throws CheckBlockException {
        long started = System.nanoTime();
        boolean fullScan = input.changedBlockIds().isEmpty();
        List<TextBlock> candidates = collectCandidates(input, fullScan);
        if (candidates.isEmpty()) {
            if (fullScan) {
                throw new BlockSkipException(BlockSkipException.SKIPPED_NO_INPUT, "No prose blocks to analyze");
            }
            long ms = Math.max(0, (System.nanoTime() - started) / 1_000_000L);
            Map<String, Object> report = new LinkedHashMap<>();
            report.put("batches", 0);
            report.put("analyzedBlocks", 0);
            report.put("stampHints", 0);
            report.put("maxBatchChars", properties.getMaxBatchChars());
            Map<String, Number> metrics = new LinkedHashMap<>();
            metrics.put("llmCalls", 0);
            metrics.put("analyzedBlocks", 0);
            metrics.put("stampHints", 0);
            metrics.put("findings", 0);
            metrics.put("ms", ms);
            return new BlockResult(List.of(), report, metrics);
        }

        Set<String> emitIds = fullScan
                ? Set.copyOf(candidates.stream().map(TextBlock::blockId).toList())
                : input.changedBlockIds();

        List<String> needles = catalog.allHintNeedles(input.rules());
        int stampHints = countStampHints(candidates, needles);

        List<Batch> batches = planBatches(candidates, properties.getMaxBatchChars());
        Map<String, TextBlock> byId = LlmFindingDraftSupport.indexBlocks(input.blocks());
        DropCounter drops = new DropCounter();
        List<FindingDraft> findings = new ArrayList<>();
        int llmCalls = 0;

        String stampsText = catalog.formatStampsVariable(input.rules(), ctx.log());
        String styleSuffix = officeStyleguideService.renderCheckSuffix(input.officeId());

        for (Batch batch : batches) {
            llmCheckSupport.ensureNotCancelled(ctx);
            if (llmCalls >= properties.getMaxLlmCallsPerRun()) {
                throw new CheckBlockException(
                        "style.stamps exceeded max LLM calls per run ("
                                + properties.getMaxLlmCallsPerRun()
                                + ")");
            }
            Map<String, Object> vars = buildVars(batch, stampsText);
            LlmResult<StyleStampsLlmOutput> result = llmCheckSupport.callStructured(
                    ctx, PROMPT_CODE, vars, StyleStampsLlmOutput.class, "style-stamps", styleSuffix);
            llmCalls++;

            List<StyleStampItem> items =
                    result.value() == null || result.value().items() == null
                            ? List.of()
                            : result.value().items();
            for (StyleStampItem item : items) {
                if (!fullScan && !emitIds.contains(item.blockId())) {
                    drops.drop();
                    continue;
                }
                LlmFindingDraftSupport.styleStampItemToFinding(item, DESCRIPTOR.id(), byId, drops)
                        .ifPresent(findings::add);
            }
        }

        long ms = Math.max(0, (System.nanoTime() - started) / 1_000_000L);
        Map<String, Object> report = new LinkedHashMap<>();
        report.put("batches", batches.size());
        report.put("analyzedBlocks", candidates.size());
        report.put("stampHints", stampHints);
        report.put("maxBatchChars", properties.getMaxBatchChars());

        Map<String, Number> metrics = new LinkedHashMap<>();
        metrics.put("llmCalls", llmCalls);
        metrics.put("analyzedBlocks", candidates.size());
        metrics.put("stampHints", stampHints);
        metrics.put("findings", findings.size());
        metrics.put("ms", ms);
        drops.mergeInto(metrics);

        return new BlockResult(findings, report, metrics);
    }

    private static List<TextBlock> collectCandidates(CheckInput input, boolean fullScan) {
        List<TextBlock> candidates = new ArrayList<>();
        Set<String> changed = input.changedBlockIds();
        for (TextBlock block : input.blocks()) {
            if ("codeBlock".equals(block.type())) {
                continue;
            }
            String text = block.text();
            if (text == null || text.isBlank()) {
                continue;
            }
            if (!fullScan && !changed.contains(block.blockId())) {
                continue;
            }
            candidates.add(block);
        }
        return candidates;
    }

    private static int countStampHints(List<TextBlock> candidates, List<String> needles) {
        int count = 0;
        for (String needle : needles) {
            if (needle == null || needle.isBlank()) {
                continue;
            }
            for (TextBlock block : candidates) {
                String text = block.text();
                if (text != null
                        && text.toLowerCase(LOCALE_RU).contains(needle.toLowerCase(LOCALE_RU))) {
                    count++;
                    break;
                }
            }
        }
        return count;
    }

    private Map<String, Object> buildVars(Batch batch, String stampsText) throws CheckBlockException {
        try {
            List<Map<String, String>> payload = new ArrayList<>();
            for (TextBlock block : batch.blocks()) {
                payload.add(Map.of("blockId", block.blockId(), "text", block.text()));
            }
            String blocksJson = objectMapper.writeValueAsString(payload);
            return Map.of("blocks", blocksJson, "stamps", stampsText == null ? "" : stampsText);
        } catch (JacksonException e) {
            throw new CheckBlockException("Failed to serialize blocks for LLM", e);
        }
    }

    private record Batch(List<TextBlock> blocks, int charBudgetUsed) {}

    static List<Batch> planBatches(List<TextBlock> candidatesInDocumentOrder, int maxBatchChars) {
        List<Batch> batches = new ArrayList<>();
        List<TextBlock> current = new ArrayList<>();
        int sumChars = 0;
        for (TextBlock block : candidatesInDocumentOrder) {
            int length = block.text().length();
            if (current.isEmpty()) {
                current.add(block);
                sumChars = length;
            } else if (sumChars + length <= maxBatchChars) {
                current.add(block);
                sumChars += length;
            } else {
                batches.add(new Batch(List.copyOf(current), sumChars));
                current.clear();
                current.add(block);
                sumChars = length;
            }
        }
        if (!current.isEmpty()) {
            batches.add(new Batch(List.copyOf(current), sumChars));
        }
        return batches;
    }
}