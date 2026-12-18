// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.style;

public record StyleLongSentencesConfig(int longMinWords, int minRunLength) {

    public static StyleLongSentencesConfig defaults() {
        return new StyleLongSentencesConfig(25, 3);
    }
}