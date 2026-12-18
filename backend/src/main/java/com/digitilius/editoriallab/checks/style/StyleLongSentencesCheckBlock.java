// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.style;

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
import com.digitilius.editoriallab.checks.style.StyleLongSentencesEngine.ScanResult;
import com.digitilius.editoriallab.checks.style.StyleLongSentencesHit.AnchorSpan;
import com.digitilius.editoriallab.entity.CheckType;
import com.digitilius.editoriallab.entity.FindingSeverity;
import com.digitilius.editoriallab.entity.FindingType;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

@Component("editlab_StyleLongSentencesCheckBlock")
public class StyleLongSentencesCheckBlock implements CheckBlock {

    private static final BlockDescriptor DESCRIPTOR = new BlockDescriptor(
            "style.long-sentences",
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
        StyleLongSentencesConfig config = StyleLongSentencesConfig.defaults();
        boolean fullScan = input.changedBlockIds().isEmpty();
        Set<String> changedIds = input.changedBlockIds();

        List<TextBlock> blocksForScan = new ArrayList<>();
        for (TextBlock block : input.blocks()) {
            if (ctx.cancelled()) {
                break;
            }
            blocksForScan.add(block);
        }

        ScanResult scan = StyleLongSentencesEngine.scanDocument(blocksForScan, config);
        Map<String, Number> findingsByRule = new LinkedHashMap<>();

        List<FindingDraft> findings = new ArrayList<>();
        LinkedHashSet<String> dedupe = new LinkedHashSet<>();
        for (StyleLongSentencesHit hit : scan.hits()) {
            if (!fullScan && !anyAnchorInChanged(hit, changedIds)) {
                continue;
            }
            StringBuilder dedupeKeyBuilder = new StringBuilder(hit.ruleId());
            for (AnchorSpan span : hit.anchors()) {
                dedupeKeyBuilder.append('|').append(span.blockId()).append(':').append(span.start()).append('-').append(span.end());
            }
            String dedupeKey = dedupeKeyBuilder.toString();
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
                    StyleLongSentencesFingerprint.build(hit.ruleId(), hit.fingerprintKey()),
                    null,
                    null,
                    List.of()));
            findingsByRule.merge(hit.ruleId(), 1, (a, b) -> a.intValue() + b.intValue());
        }

        long ms = Math.max(0, (System.nanoTime() - started) / 1_000_000L);
        Map<String, Object> report =
                Map.of("findingsByRule", findingsByRule, "thresholds", thresholdSnapshot(config));
        Map<String, Number> metrics = Map.of(
                "sentences",
                scan.sentences(),
                "longSentences",
                scan.longSentences(),
                "findings",
                findings.size(),
                "ms",
                ms);
        return new BlockResult(findings, report, metrics);
    }

    private static Map<String, Number> thresholdSnapshot(StyleLongSentencesConfig config) {
        Map<String, Number> t = new LinkedHashMap<>();
        t.put("longMinWords", config.longMinWords());
        t.put("minRunLength", config.minRunLength());
        return t;
    }

    private static boolean anyAnchorInChanged(StyleLongSentencesHit hit, Set<String> changedIds) {
        for (AnchorSpan span : hit.anchors()) {
            if (changedIds.contains(span.blockId())) {
                return true;
            }
        }
        return false;
    }
}