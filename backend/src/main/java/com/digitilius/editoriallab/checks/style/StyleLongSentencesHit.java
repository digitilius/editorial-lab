// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.style;

import java.util.List;

public record StyleLongSentencesHit(
        String ruleId,
        String title,
        String explanation,
        String fingerprintKey,
        List<AnchorSpan> anchors) {

    public record AnchorSpan(String blockId, int start, int end) {}
}