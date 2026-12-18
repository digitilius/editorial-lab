// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.model;

import com.digitilius.editoriallab.entity.ClaimStatus;
import com.digitilius.editoriallab.entity.FindingSeverity;
import com.digitilius.editoriallab.entity.FindingType;
import java.util.List;
import org.springframework.lang.Nullable;

/** One finding produced by a check block before engine validation. */
public record FindingDraft(
        FindingType type,
        FindingSeverity severity,
        String title,
        String explanation,
        List<AnchorDraft> anchors,
        @Nullable Suggestion suggestion,
        boolean autoFix,
        String fingerprint,
        ClaimStatus claimStatus,
        String requirementQuote,
        List<SourceRefDraft> sources) {

    public FindingDraft {
        anchors = anchors == null ? List.of() : List.copyOf(anchors);
        sources = sources == null ? List.of() : List.copyOf(sources);
    }
}