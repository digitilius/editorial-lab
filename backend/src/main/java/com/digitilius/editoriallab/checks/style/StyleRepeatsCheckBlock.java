// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.style;

import com.digitilius.editoriallab.checks.input.NeighborBlockIds;
import com.digitilius.editoriallab.checks.model.AnchorDraft;
import com.digitilius.editoriallab.checks.model.BlockDescriptor;
import com.digitilius.editoriallab.checks.model.BlockEngine;
import com.digitilius.editoriallab.checks.model.BlockResult;
import com.digitilius.editoriallab.checks.model.BlockScope;
import com.digitilius.editoriallab.checks.model.CheckInput;
import com.digitilius.editoriallab.checks.model.FindingDraft;
import com.digitilius.editoriallab.checks.model.TextBlock;
import com.digitilius.editoriallab.checks.spi.BlockContext;
import com.digitilius.editoriallab.checks.spi.CheckBlock;
import com.digitilius.editoriallab.checks.style.GlossaryRepeatExclusions.Index;
import com.digitilius.editoriallab.checks.style.StyleRepeatsHit.AnchorSpan;
import com.digitilius.editoriallab.entity.CheckType;
import com.digitilius.editoriallab.entity.FindingSeverity;
import com.digitilius.editoriallab.entity.FindingType;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

@Component("editlab_StyleRepeatsCheckBlock")
public class StyleRepeatsCheckBlock implements CheckBlock {

    private static final BlockDescriptor DESCRIPTOR = new BlockDescriptor(
            "style.repeats",
            CheckType.STYLE,
            BlockEngine.DETERMINISTIC,
            BlockScope.BLOCK,
            1,
            Set.of(),
            Duration.ofSeconds(30),
            false);

    @Override
    public BlockDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public BlockResult run(CheckInput input, BlockContext ctx) {
        long started = System.nanoTime();
        StyleRepeatsConfig config = StyleRepeatsConfig.defaults();
        Index glossary = GlossaryRepeatExclusions.compile(input.rules().dictionaries());
        boolean fullScan = input.changedBlockIds().isEmpty();
        List<TextBlock> allBlocks = input.blocks();
        Set<String> emitIds =
                fullScan ? NeighborBlockIds.allTextBlockIds(allBlocks) : NeighborBlockIds.expandEmit(
                        allBlocks, input.changedBlockIds(), config.neighborRadius());

        // Focal blocks are the changed blocks plus their +/-1 neighbours (the emit set),
        // so repeats inside a neighbouring block are recomputed on partial runs.
        Set<String> focalIds = emitIds;
        List<TextBlock> documentTextBlocks = neighborTextBlocks(allBlocks);

        List<StyleRepeatsHit> rawHits = new ArrayList<>();
        Map<String, Number> findingsByRule = new LinkedHashMap<>();
        int blocksScanned = 0;

        StyleRepeatsHit concessive = StyleRepeatsEngine.scanConcessiveDocument(documentTextBlocks, config);
        if (concessive != null && anyAnchorInEmit(concessive, emitIds)) {
            rawHits.add(concessive);
        }

        Set<String> frequentKeys = new HashSet<>();
        List<StyleRepeatsHit> nearbyHits = new ArrayList<>();

        for (String focalId : focalIds) {
            if (ctx.cancelled()) {
                break;
            }
            TextBlock focal = findBlock(allBlocks, focalId);
            if (focal == null || "codeBlock".equals(focal.type())) {
                continue;
            }
            blocksScanned++;
            List<TextBlock> context =
                    NeighborBlockIds.neighborContext(allBlocks, focalId, config.neighborRadius());

            for (StyleRepeatsHit hit : StyleRepeatsEngine.scanFrequent(focal, glossary, config)) {
                rawHits.add(hit);
                if (hit.anchors().size() == 1) {
                    AnchorSpan a = hit.anchors().getFirst();
                    frequentKeys.add(a.blockId() + "\0" + hit.fingerprintKey());
                }
            }
            for (StyleRepeatsHit hit : StyleRepeatsEngine.scanNearby(context, glossary, config)) {
                if (hit.anchors().size() != 1) {
                    continue;
                }
                AnchorSpan a = hit.anchors().getFirst();
                String key = a.blockId() + "\0" + hit.fingerprintKey();
                if (frequentKeys.contains(key)) {
                    continue;
                }
                nearbyHits.add(hit);
            }
            rawHits.addAll(StyleRepeatsEngine.scanOpeningSentences(context, glossary, config));
            rawHits.addAll(StyleRepeatsEngine.scanOpeningParagraphs(context, glossary, config));
        }

        // word.frequent wins over word.nearby for the same block and word, regardless of focal order.
        for (StyleRepeatsHit hit : nearbyHits) {
            AnchorSpan a = hit.anchors().getFirst();
            if (!frequentKeys.contains(a.blockId() + "\0" + hit.fingerprintKey())) {
                rawHits.add(hit);
            }
        }

        List<FindingDraft> findings = new ArrayList<>();
        LinkedHashSet<String> dedupe = new LinkedHashSet<>();
        for (StyleRepeatsHit hit : rawHits) {
            if (!anyAnchorInEmit(hit, emitIds)) {
                continue;
            }
            String dedupeKey = dedupeKey(hit);
            if (!dedupe.add(dedupeKey)) {
                continue;
            }
            List<AnchorDraft> anchors = new ArrayList<>();
            for (AnchorSpan span : hit.anchors()) {
                anchors.add(new AnchorDraft.ByOffsets(span.blockId(), span.start(), span.end()));
            }
            findings.add(new FindingDraft(
                    FindingType.STYLE,
                    FindingSeverity.ADVISORY,
                    hit.title(),
                    hit.explanation(),
                    anchors,
                    null,
                    false,
                    StyleRepeatsFingerprint.build(hit.ruleId(), hit.fingerprintKey()),
                    null,
                    null,
                    List.of()));
            findingsByRule.merge(hit.ruleId(), 1, (a, b) -> a.intValue() + b.intValue());
        }

        long ms = Math.max(0, (System.nanoTime() - started) / 1_000_000L);
        Map<String, Object> report = Map.of("findingsByRule", findingsByRule, "thresholds", thresholdSnapshot(config));
        Map<String, Number> metrics =
                Map.of("blocksScanned", blocksScanned, "findings", findings.size(), "ms", ms);
        return new BlockResult(findings, report, metrics);
    }

    private static Map<String, Number> thresholdSnapshot(StyleRepeatsConfig config) {
        Map<String, Number> t = new LinkedHashMap<>();
        t.put("nearbyWordWindow", config.nearbyWordWindow());
        t.put("minSignificantWordLength", config.minSignificantWordLength());
        t.put("frequentMinCount", config.frequentMinCount());
        t.put("concessiveMaxOccurrences", config.concessiveMaxOccurrences());
        t.put("openingPrefixWords", config.openingPrefixWords());
        t.put("openingMinOccurrences", config.openingMinOccurrences());
        return t;
    }

    private static Set<String> focalBlockIds(List<TextBlock> blocks, Set<String> changed, boolean fullScan) {
        if (fullScan) {
            return NeighborBlockIds.allTextBlockIds(blocks);
        }
        LinkedHashSet<String> focal = new LinkedHashSet<>();
        for (String id : changed) {
            TextBlock block = findBlock(blocks, id);
            if (block != null && !"codeBlock".equals(block.type())) {
                focal.add(id);
            }
        }
        return focal;
    }

    private static List<TextBlock> neighborTextBlocks(List<TextBlock> blocks) {
        List<TextBlock> result = new ArrayList<>();
        for (TextBlock block : blocks) {
            if (block != null && !"codeBlock".equals(block.type())) {
                result.add(block);
            }
        }
        return result;
    }

    private static TextBlock findBlock(List<TextBlock> blocks, String id) {
        for (TextBlock block : blocks) {
            if (block.blockId().equals(id)) {
                return block;
            }
        }
        return null;
    }

    private static boolean anyAnchorInEmit(StyleRepeatsHit hit, Set<String> emitIds) {
        for (AnchorSpan span : hit.anchors()) {
            if (emitIds.contains(span.blockId())) {
                return true;
            }
        }
        return false;
    }

    private static String dedupeKey(StyleRepeatsHit hit) {
        StringBuilder sb = new StringBuilder(hit.ruleId()).append('|');
        for (AnchorSpan span : hit.anchors()) {
            sb.append(span.blockId())
                    .append(':')
                    .append(span.start())
                    .append('-')
                    .append(span.end())
                    .append(';');
        }
        return sb.toString();
    }
}