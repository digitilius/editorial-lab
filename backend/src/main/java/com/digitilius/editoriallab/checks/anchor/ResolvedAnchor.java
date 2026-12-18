// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.anchor;

/** Materialized anchor fields before persistence. */
public record ResolvedAnchor(
        String blockId,
        int startOffset,
        int endOffset,
        String quote,
        String prefix,
        String suffix) {}