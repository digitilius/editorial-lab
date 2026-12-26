// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.model;

import java.util.List;
import java.util.Set;

/** Typography rules, dictionaries, and suppressed finding fingerprints for a run. */
public record OfficeRules(
        String typographyRules,
        List<DictionarySnapshot> dictionaries,
        Set<String> suppressedFingerprints,
        List<PendingGlossaryEntrySnapshot> pendingGlossaryEntries) {

    public OfficeRules(String typographyRules, List<DictionarySnapshot> dictionaries, Set<String> suppressedFingerprints) {
        this(typographyRules, dictionaries, suppressedFingerprints, List.of());
    }

    public OfficeRules {
        dictionaries = dictionaries == null ? List.of() : List.copyOf(dictionaries);
        suppressedFingerprints = suppressedFingerprints == null ? Set.of() : Set.copyOf(suppressedFingerprints);
        pendingGlossaryEntries = pendingGlossaryEntries == null ? List.of() : List.copyOf(pendingGlossaryEntries);
    }
}