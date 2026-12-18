// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.glossary;

import java.util.Arrays;
import java.util.List;

/** Newline-separated dictionary variant lines (same rules as {@code ApiMapperSupport#parseVariants}). */
public final class GlossaryVariants {

    private GlossaryVariants() {}

    public static List<String> parseVariants(String stored) {
        if (stored == null || stored.isBlank()) {
            return List.of();
        }
        return Arrays.stream(stored.split("\n"))
                .map(String::trim)
                .filter(value -> !value.isEmpty())
                .toList();
    }
}