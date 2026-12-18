// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.style;

/** Threshold snapshot for style.repeats (defaults only in MVP). */
public record StyleRepeatsConfig(
        int neighborRadius,
        int nearbyWordWindow,
        int minSignificantWordLength,
        int frequentMinCount,
        int concessiveMaxOccurrences,
        int openingPrefixWords,
        int openingMinOccurrences) {

    public static StyleRepeatsConfig defaults() {
        return new StyleRepeatsConfig(1, 12, 4, 5, 2, 3, 2);
    }
}