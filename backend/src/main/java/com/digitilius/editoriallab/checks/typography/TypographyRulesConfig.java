// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.typography;

/** Parsed office typography settings with Russian MVP defaults. */
public record TypographyRulesConfig(boolean quotesRu, boolean dash, boolean nbsp) {

    public boolean quotesEnabled() {
        return quotesRu;
    }
}