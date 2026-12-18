// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.input;

import com.digitilius.editoriallab.checks.model.TextBlock;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** ±radius expansion over non-code blocks in document order. */
public final class NeighborBlockIds {

    private NeighborBlockIds() {}

    public static Set<String> expandEmit(List<TextBlock> blocks, Set<String> changedBlockIds, int radius) {
        if (changedBlockIds == null || changedBlockIds.isEmpty()) {
            return allTextBlockIds(blocks);
        }
        List<TextBlock> textBlocks = textBlocksInOrder(blocks);
        LinkedHashSet<String> emit = new LinkedHashSet<>();
        for (int i = 0; i < textBlocks.size(); i++) {
            TextBlock block = textBlocks.get(i);
            if (!changedBlockIds.contains(block.blockId())) {
                continue;
            }
            emit.add(block.blockId());
            for (int r = 1; r <= radius; r++) {
                if (i - r >= 0) {
                    emit.add(textBlocks.get(i - r).blockId());
                }
                if (i + r < textBlocks.size()) {
                    emit.add(textBlocks.get(i + r).blockId());
                }
            }
        }
        return emit;
    }

    public static List<TextBlock> neighborContext(List<TextBlock> blocks, String focalBlockId, int radius) {
        List<TextBlock> textBlocks = textBlocksInOrder(blocks);
        int focal = -1;
        for (int i = 0; i < textBlocks.size(); i++) {
            if (textBlocks.get(i).blockId().equals(focalBlockId)) {
                focal = i;
                break;
            }
        }
        if (focal < 0) {
            return List.of();
        }
        int from = Math.max(0, focal - radius);
        int to = Math.min(textBlocks.size() - 1, focal + radius);
        List<TextBlock> slice = new ArrayList<>();
        for (int i = from; i <= to; i++) {
            slice.add(textBlocks.get(i));
        }
        return List.copyOf(slice);
    }

    public static Set<String> allTextBlockIds(List<TextBlock> blocks) {
        LinkedHashSet<String> ids = new LinkedHashSet<>();
        for (TextBlock block : textBlocksInOrder(blocks)) {
            ids.add(block.blockId());
        }
        return ids;
    }

    private static List<TextBlock> textBlocksInOrder(List<TextBlock> blocks) {
        if (blocks == null || blocks.isEmpty()) {
            return List.of();
        }
        List<TextBlock> result = new ArrayList<>();
        for (TextBlock block : blocks) {
            if (block != null && !"codeBlock".equals(block.type())) {
                result.add(block);
            }
        }
        return result;
    }
}