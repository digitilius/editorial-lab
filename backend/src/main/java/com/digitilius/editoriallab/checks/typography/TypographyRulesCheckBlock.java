// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.typography;

import com.digitilius.editoriallab.checks.model.AnchorDraft;
import com.digitilius.editoriallab.checks.model.BlockDescriptor;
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
import com.digitilius.editoriallab.entity.FindingSeverity;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

@Component("editlab_TypographyRulesCheckBlock")
public class TypographyRulesCheckBlock implements CheckBlock {

    private static final BlockDescriptor DESCRIPTOR = new BlockDescriptor(
            "typography.rules",
            CheckType.TYPOGRAPHY,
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
        TypographyRulesConfig config =
                TypographyRulesConfigParser.parse(input.rules().typographyRules(), ctx.log());
        boolean fullScan = input.changedBlockIds().isEmpty();

        List<FindingDraft> findings = new ArrayList<>();
        Map<String, Number> findingsByRule = new LinkedHashMap<>();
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
            List<TypographyHit> hits = TypographyRulesEngine.scan(block.text(), config);
            for (TypographyHit hit : hits) {
                String span = block.text().substring(hit.start(), hit.end());
                findings.add(new FindingDraft(
                        hit.type(),
                        FindingSeverity.MANDATORY,
                        hit.title(),
                        hit.explanation(),
                        List.of(new AnchorDraft.ByOffsets(block.blockId(), hit.start(), hit.end())),
                        new Suggestion(hit.replacement()),
                        true,
                        TypographyFingerprint.build(hit.ruleId(), span),
                        null,
                        null,
                        List.of()));
                findingsByRule.merge(hit.ruleId(), 1, (a, b) -> a.intValue() + b.intValue());
            }
        }

        long ms = Math.max(0, (System.nanoTime() - started) / 1_000_000L);
        Map<String, Object> rules = Map.of(
                "quotes", config.quotesEnabled(),
                "dash", config.dash(),
                "nbsp", config.nbsp());
        Map<String, Object> report = Map.of("rules", rules, "findingsByRule", findingsByRule);
        Map<String, Number> metrics =
                Map.of("blocksScanned", blocksScanned, "findings", findings.size(), "ms", ms);
        return new BlockResult(findings, report, metrics);
    }
}