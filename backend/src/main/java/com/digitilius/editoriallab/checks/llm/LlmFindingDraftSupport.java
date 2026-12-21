// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.llm;

import com.digitilius.editoriallab.checks.model.AnchorDraft;
import com.digitilius.editoriallab.checks.model.FindingDraft;
import com.digitilius.editoriallab.checks.model.Suggestion;
import com.digitilius.editoriallab.checks.model.TextBlock;
import com.digitilius.editoriallab.entity.FindingSeverity;
import com.digitilius.editoriallab.entity.FindingType;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

public final class LlmFindingDraftSupport {

    private static final String STYLE_STAMP_TITLE = "Стилистический штамп";

    private LlmFindingDraftSupport() {}

    public static final class DropCounter {
        private int count;

        public void drop() {
            count++;
        }

        public int count() {
            return count;
        }

        public void mergeInto(Map<String, Number> metrics) {
            if (count <= 0) {
                return;
            }
            Number existing = metrics.get("droppedFindings");
            int total = count + (existing == null ? 0 : existing.intValue());
            metrics.put("droppedFindings", total);
        }
    }

    public static Map<String, TextBlock> indexBlocks(List<TextBlock> blocks) {
        return blocks.stream().collect(Collectors.toMap(TextBlock::blockId, Function.identity(), (a, b) -> a));
    }

    public static Optional<AnchorDraft.ByQuote> tryQuoteAnchor(
            String blockId, String quote, Map<String, TextBlock> byId, DropCounter drops) {
        if (blockId == null || blockId.isBlank()) {
            drops.drop();
            return Optional.empty();
        }
        if (quote == null || quote.isBlank()) {
            drops.drop();
            return Optional.empty();
        }
        if (!byId.containsKey(blockId)) {
            drops.drop();
            return Optional.empty();
        }
        return Optional.of(new AnchorDraft.ByQuote(blockId, quote));
    }

    public static Optional<FindingDraft> styleStampItemToFinding(
            StyleStampItem item,
            String blockDescriptorId,
            Map<String, TextBlock> byId,
            DropCounter drops) {
        Optional<AnchorDraft.ByQuote> anchor =
                tryQuoteAnchor(item.blockId(), item.quote(), byId, drops);
        if (anchor.isEmpty()) {
            return Optional.empty();
        }
        Suggestion suggestion = null;
        String replacement = item.replacement();
        if (replacement != null && !replacement.isBlank()) {
            suggestion = new Suggestion(replacement);
        }
        return Optional.of(new FindingDraft(
                FindingType.STYLE,
                FindingSeverity.ADVISORY,
                STYLE_STAMP_TITLE,
                item.explanation(),
                List.of(anchor.get()),
                suggestion,
                false,
                LlmFingerprint.build(blockDescriptorId, "stamp", item.quote()),
                null,
                null,
                List.of()));
    }
}