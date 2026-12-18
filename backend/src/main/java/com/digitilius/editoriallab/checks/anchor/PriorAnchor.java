// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.anchor;

import com.digitilius.editoriallab.entity.Anchor;

/** Snapshot of a persisted anchor on the version being replaced at commit. */
public record PriorAnchor(
        String blockId,
        int startOffset,
        int endOffset,
        String quote,
        String prefix,
        String suffix) {

    public PriorAnchor {
        quote = quote == null ? "" : quote;
        prefix = prefix == null ? "" : prefix;
        suffix = suffix == null ? "" : suffix;
    }

    public static PriorAnchor from(Anchor anchor) {
        return new PriorAnchor(
                anchor.getBlockId(),
                anchor.getStartOffset(),
                anchor.getEndOffset(),
                anchor.getQuote(),
                anchor.getPrefix(),
                anchor.getSuffix());
    }

    public boolean isPoint() {
        return startOffset == endOffset && quote.isEmpty();
    }
}