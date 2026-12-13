// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.document;

import tools.jackson.databind.JsonNode;

import java.util.Map;

/**
 * Result of {@link DocumentProcessor}: normalized ProseMirror JSON plus derived plain text and block ranges.
 *
 * @param document normalized document tree (mutable nodes may have been updated in place)
 * @param json serialized normalized document (no insignificant whitespace)
 * @param blockIdsChanged whether any {@code blockId} was assigned or replaced
 * @param plainText concatenation of text blocks in document order, separated by {@code \n\n}
 * @param blockRanges text-block {@code blockId} to half-open range in {@link #plainText()} (UTF-16)
 */
public record NormalizedDocument(
        JsonNode document,
        String json,
        boolean blockIdsChanged,
        String plainText,
        Map<String, IntRange> blockRanges) {}