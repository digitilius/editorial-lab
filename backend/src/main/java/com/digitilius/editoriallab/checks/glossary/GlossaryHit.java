// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.glossary;

import com.digitilius.editoriallab.entity.DictionaryKind;
import com.digitilius.editoriallab.entity.FindingSeverity;

/** One glossary match after overlap resolution. */
record GlossaryHit(
        int start,
        int end,
        String matchedSpan,
        String entryTerm,
        DictionaryKind kind,
        String replacement,
        FindingSeverity severity,
        String title,
        String explanation,
        boolean spanConflict) {}