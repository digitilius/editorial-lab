// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.document;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Plain text, per-block ranges, and ordered text blocks from a committed document. */
public record DocumentTextIndex(
        List<TextBlockSlice> blocks, String plainText, Map<String, IntRange> blockRanges) {

    public DocumentTextIndex {
        blocks = blocks == null ? List.of() : List.copyOf(blocks);
        plainText = plainText == null ? "" : plainText;
        blockRanges = blockRanges == null ? Map.of() : Map.copyOf(blockRanges);
    }

    public Map<String, TextBlockSlice> blocksById() {
        Map<String, TextBlockSlice> byId = new LinkedHashMap<>();
        for (TextBlockSlice block : blocks) {
            if (byId.put(block.blockId(), block) != null) {
                throw new IllegalStateException("Duplicate blockId: " + block.blockId());
            }
        }
        return Map.copyOf(byId);
    }
}