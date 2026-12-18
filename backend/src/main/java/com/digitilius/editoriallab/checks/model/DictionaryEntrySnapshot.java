// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.model;

import com.digitilius.editoriallab.entity.FindingSeverity;

/** One dictionary row passed into deterministic checks. */
public record DictionaryEntrySnapshot(
        String term,
        String variants,
        String preferred,
        String rule,
        String comment,
        FindingSeverity severity) {}