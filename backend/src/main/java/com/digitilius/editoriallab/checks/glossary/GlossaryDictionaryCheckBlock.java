// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.glossary;

import com.digitilius.editoriallab.checks.glossary.GlossaryDictionaryEngine.GlossaryIndex;
import com.digitilius.editoriallab.checks.model.AnchorDraft;
import com.digitilius.editoriallab.checks.model.BlockDescriptor;
import com.digitilius.editoriallab.checks.model.DictionaryEntrySnapshot;
import com.digitilius.editoriallab.checks.model.DictionarySnapshot;
import com.digitilius.editoriallab.checks.model.PendingGlossaryEntrySnapshot;
import com.digitilius.editoriallab.checks.model.BlockEngine;
import com.digitilius.editoriallab.checks.model.BlockResult;
import com.digitilius.editoriallab.checks.model.BlockScope;
import com.digitilius.editoriallab.checks.model.CheckInput;
import com.digitilius.editoriallab.checks.model.FindingDraft;
import com.digitilius.editoriallab.checks.model.Suggestion;
import com.digitilius.editoriallab.checks.model.TextBlock;
import com.digitilius.editoriallab.checks.spi.BlockContext;
import com.digitilius.editoriallab.checks.spi.CheckBlock;
import com.digitilius.editoriallab.entity.CheckType;
import com.digitilius.editoriallab.entity.DictionaryKind;
import com.digitilius.editoriallab.entity.FindingSeverity;
import com.digitilius.editoriallab.entity.FindingType;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

@Component("editlab_GlossaryDictionaryCheckBlock")
public class GlossaryDictionaryCheckBlock implements CheckBlock {

    private static final BlockDescriptor DESCRIPTOR = new BlockDescriptor(
            "glossary.dictionary",
            CheckType.GLOSSARY,
            BlockEngine.DETERMINISTIC,
            BlockScope.BLOCK,
            1,
            Set.of(),
            Duration.ofSeconds(30),
            true);

    @Override
    public BlockDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public BlockResult run(CheckInput input, BlockContext ctx) {
        long started = System.nanoTime();
        GlossaryIndex index = GlossaryDictionaryEngine.compile(input.rules().dictionaries());
        boolean fullScan = input.changedBlockIds().isEmpty();

        List<FindingDraft> findings = new ArrayList<>();
        Map<String, Number> findingsByKind = new LinkedHashMap<>();
        findingsByKind.put("glossary", 0);
        findingsByKind.put("styleguide", 0);
        findingsByKind.put("stopwords", 0);
        int blocksScanned = 0;

        for (TextBlock block : input.blocks()) {
            if (ctx.cancelled()) {
                break;
            }
            if (!fullScan && !input.changedBlockIds().contains(block.blockId())) {
                continue;
            }
            if ("codeBlock".equals(block.type())) {
                continue;
            }

            blocksScanned++;
            List<GlossaryHit> hits = GlossaryDictionaryEngine.scan(block.text(), index);
            for (GlossaryHit hit : hits) {
                boolean hasReplacement = hit.replacement() != null;
                boolean autoFix = hasReplacement && !hit.spanConflict();
                Suggestion suggestion = hasReplacement ? new Suggestion(hit.replacement()) : null;
                String kindKey = hit.kind().getId();
                findingsByKind.merge(kindKey, 1, (a, b) -> a.intValue() + b.intValue());
                findings.add(new FindingDraft(
                        FindingType.GLOSSARY,
                        hit.severity(),
                        hit.title(),
                        hit.explanation(),
                        List.of(new AnchorDraft.ByOffsets(block.blockId(), hit.start(), hit.end())),
                        suggestion,
                        autoFix,
                        GlossaryFingerprint.build(hit.kind(), hit.entryTerm(), hit.matchedSpan()),
                        null,
                        null,
                        List.of(),
                        null));
            }
            addPendingGlossaryFindings(input, block, findings, findingsByKind);
        }

        long ms = Math.max(0, (System.nanoTime() - started) / 1_000_000L);
        Map<String, Object> report = Map.of(
                "entriesLoaded", index.entriesLoaded(),
                "findingsByKind", findingsByKind);
        Map<String, Number> metrics =
                Map.of("blocksScanned", blocksScanned, "findings", findings.size(), "ms", ms);
        return new BlockResult(findings, report, metrics);
    }

    private static void addPendingGlossaryFindings(
            CheckInput input,
            TextBlock block,
            List<FindingDraft> findings,
            Map<String, Number> findingsByKind) {
        for (PendingGlossaryEntrySnapshot pending : input.rules().pendingGlossaryEntries()) {
            DictionaryEntrySnapshot snap = new DictionaryEntrySnapshot(
                    pending.term(), pending.variants(), pending.preferred(), pending.rule(), null, null);
            GlossaryIndex index = GlossaryDictionaryEngine.compile(List.of(new DictionarySnapshot(
                    DictionaryKind.GLOSSARY, pending.entryId(), pending.term(), List.of(snap))));
            for (GlossaryHit hit : GlossaryDictionaryEngine.scan(block.text(), index)) {
                findingsByKind.merge("glossary", 1, (a, b) -> a.intValue() + b.intValue());
                findings.add(new FindingDraft(
                        FindingType.GLOSSARY,
                        FindingSeverity.ADVISORY,
                        "Спорный термин: " + pending.term(),
                        "Термин ожидает решения редактора.",
                        List.of(new AnchorDraft.ByOffsets(block.blockId(), hit.start(), hit.end())),
                        null,
                        false,
                        GlossaryFingerprint.buildPending(pending.entryId(), hit.matchedSpan()),
                        null,
                        null,
                        List.of(),
                        pending.entryId()));
            }
        }
    }
}