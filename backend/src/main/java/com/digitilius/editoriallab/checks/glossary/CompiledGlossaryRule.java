// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.glossary;

import com.digitilius.editoriallab.checks.model.DictionaryEntrySnapshot;
import com.digitilius.editoriallab.entity.DictionaryKind;
import com.digitilius.editoriallab.entity.FindingSeverity;

/** One trigger string compiled from a dictionary entry. */
record CompiledGlossaryRule(
        String trigger,
        String entryTerm,
        String canonical,
        DictionaryKind kind,
        int dictionaryOrder,
        int entryOrder,
        String replacement,
        FindingSeverity severity,
        String rule,
        String comment) {

    static CompiledGlossaryRule from(
            String trigger,
            DictionaryKind kind,
            int dictionaryOrder,
            int entryOrder,
            DictionaryEntrySnapshot entry,
            String replacement,
            String canonical) {
        FindingSeverity severity = entry.severity() != null ? entry.severity() : FindingSeverity.MANDATORY;
        return new CompiledGlossaryRule(
                trigger,
                entry.term(),
                canonical,
                kind,
                dictionaryOrder,
                entryOrder,
                replacement,
                severity,
                entry.rule(),
                entry.comment());
    }
}