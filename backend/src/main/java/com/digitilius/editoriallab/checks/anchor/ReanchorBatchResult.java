// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.anchor;

import com.digitilius.editoriallab.entity.Anchor;
import com.digitilius.editoriallab.entity.Finding;
import java.util.List;

public record ReanchorBatchResult(List<Anchor> newAnchors, List<Finding> updatedFindings) {
    public ReanchorBatchResult {
        newAnchors = newAnchors == null ? List.of() : List.copyOf(newAnchors);
        updatedFindings = updatedFindings == null ? List.of() : List.copyOf(updatedFindings);
    }
}