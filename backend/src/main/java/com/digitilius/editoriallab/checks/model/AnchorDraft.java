// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.model;

/** Location of a finding in the document (offsets or quote). */
public sealed interface AnchorDraft permits AnchorDraft.ByOffsets, AnchorDraft.ByQuote {

    record ByOffsets(String blockId, int start, int end) implements AnchorDraft {}

    record ByQuote(String blockId, String quote) implements AnchorDraft {}
}