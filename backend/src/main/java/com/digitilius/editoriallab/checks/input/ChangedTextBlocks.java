// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.input;

import com.digitilius.editoriallab.document.DocumentTextIndex;
import com.digitilius.editoriallab.document.TextBlockSlice;
import com.digitilius.editoriallab.entity.TextVersion;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Returns text blockIds that are ADDED or CHANGED between two committed versions.
 * Compares {@link DocumentTextIndex} blockId → text (from {@link CheckInputService#indexTextVersion}).
 * REMOVED ids are omitted (no job for deleted blocks).
 */
public final class ChangedTextBlocks {

    private ChangedTextBlocks() {}

    public static Set<String> between(
            TextVersion baseline, TextVersion current, CheckInputService indexService) {
        Objects.requireNonNull(baseline, "baseline");
        Objects.requireNonNull(current, "current");
        Objects.requireNonNull(indexService, "indexService");

        DocumentTextIndex baselineIndex = indexService.indexTextVersion(baseline);
        DocumentTextIndex currentIndex = indexService.indexTextVersion(current);
        Map<String, TextBlockSlice> baselineById = baselineIndex.blocksById();

        Set<String> changed = new LinkedHashSet<>();
        for (TextBlockSlice block : currentIndex.blocks()) {
            TextBlockSlice prior = baselineById.get(block.blockId());
            if (prior == null || !Objects.equals(prior.text(), block.text())) {
                changed.add(block.blockId());
            }
        }
        return Set.copyOf(changed);
    }
}