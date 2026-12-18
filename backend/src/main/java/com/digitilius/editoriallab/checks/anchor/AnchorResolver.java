// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.anchor;

import com.digitilius.editoriallab.checks.model.AnchorDraft;
import com.digitilius.editoriallab.checks.model.TextBlock;
import com.digitilius.editoriallab.document.DocumentTextIndex;
import com.digitilius.editoriallab.document.TextBlockSlice;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/** Deterministic anchor materialization from drafts. */
public final class AnchorResolver {

    public static final int CONTEXT_MAX_LEN = 32;

    private AnchorResolver() {}

    public static ResolvedAnchor resolveByOffsets(AnchorDraft.ByOffsets draft, Map<String, TextBlock> blocksById) {
        String blockId = draft.blockId();
        if (blockId == null || blockId.isBlank()) {
            throw new AnchorBoundsException("blockId is required");
        }
        TextBlock block = blocksById.get(blockId);
        if (block == null) {
            throw new AnchorBoundsException("Unknown blockId: " + blockId);
        }
        int start = draft.start();
        int end = draft.end();
        String text = block.text();
        int len = text.length();
        if (start < 0 || end < start || end > len) {
            throw new AnchorBoundsException(
                    "Invalid offsets [" + start + ", " + end + ") for block length " + len);
        }
        String quote = text.substring(start, end);
        String prefix = text.substring(Math.max(0, start - CONTEXT_MAX_LEN), start);
        String suffix = text.substring(end, Math.min(len, end + CONTEXT_MAX_LEN));
        return new ResolvedAnchor(blockId, start, end, quote, prefix, suffix);
    }

    public static ResolvedAnchor resolveByOffsets(AnchorDraft.ByOffsets draft, DocumentTextIndex index) {
        Map<String, TextBlock> blocksById = new HashMap<>();
        for (TextBlockSlice slice : index.blocks()) {
            blocksById.put(slice.blockId(), new TextBlock(slice.blockId(), slice.type(), slice.text()));
        }
        return resolveByOffsets(draft, blocksById);
    }

    public static ResolvedAnchor resolve(AnchorDraft draft, Map<String, TextBlock> blocksById) {
        return switch (draft) {
            case AnchorDraft.ByOffsets offsets -> resolveByOffsets(offsets, blocksById);
            case AnchorDraft.ByQuote ignored ->
                    throw new UnsupportedOperationException(
                            "Quote-based anchor resolution is not part of 3.7; planned with LLM output validation");
        };
    }

    /**
     * Exact {@code indexOf} of {@code quote} in the block text. When multiple matches exist, the first
     * occurrence is used.
     */
    public static String contextPrefix(String text, int start) {
        return text.substring(Math.max(0, start - CONTEXT_MAX_LEN), start);
    }

    public static String contextSuffix(String text, int end) {
        int len = text.length();
        return text.substring(end, Math.min(len, end + CONTEXT_MAX_LEN));
    }

    public static java.util.List<Integer> findAllOccurrences(String text, String needle) {
        if (needle == null || needle.isEmpty()) {
            return java.util.List.of();
        }
        java.util.List<Integer> hits = new java.util.ArrayList<>();
        int from = 0;
        while (from <= text.length() - needle.length()) {
            int idx = text.indexOf(needle, from);
            if (idx < 0) {
                break;
            }
            hits.add(idx);
            from = idx + 1;
        }
        return hits;
    }

    public static Optional<ResolvedAnchor> resolveByQuoteExact(
            AnchorDraft.ByQuote draft, Map<String, TextBlock> blocksById) {
        String blockId = draft.blockId();
        if (blockId == null || blockId.isBlank()) {
            return Optional.empty();
        }
        String quote = draft.quote();
        if (quote == null || quote.isEmpty()) {
            return Optional.empty();
        }
        TextBlock block = blocksById.get(blockId);
        if (block == null) {
            return Optional.empty();
        }
        String text = block.text();
        int start = text.indexOf(quote);
        if (start < 0) {
            return Optional.empty();
        }
        int end = start + quote.length();
        String prefix = text.substring(Math.max(0, start - CONTEXT_MAX_LEN), start);
        String suffix = text.substring(end, Math.min(text.length(), end + CONTEXT_MAX_LEN));
        return Optional.of(new ResolvedAnchor(blockId, start, end, quote, prefix, suffix));
    }
}