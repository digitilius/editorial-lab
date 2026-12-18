// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.model;

import com.digitilius.editoriallab.entity.DictionaryKind;
import java.util.List;
import java.util.UUID;

/** Office dictionary content at run time. */
public record DictionarySnapshot(
        DictionaryKind kind, UUID dictionaryId, String name, List<DictionaryEntrySnapshot> entries) {

    public DictionarySnapshot {
        entries = entries == null ? List.of() : List.copyOf(entries);
    }
}