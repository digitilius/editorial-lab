// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import java.time.LocalDate;
import java.util.Optional;

/**
 * Partial update for article metadata. A field wrapped in {@link Optional#empty()} is left unchanged;
 * {@link #clearDeadline()} removes the deadline explicitly.
 */
public record ArticlePatchCommand(
        Optional<String> title,
        Optional<String> requirementsText,
        Optional<LocalDate> deadline,
        boolean clearDeadline
) {
    public static ArticlePatchCommand empty() {
        return new ArticlePatchCommand(Optional.empty(), Optional.empty(), Optional.empty(), false);
    }
}