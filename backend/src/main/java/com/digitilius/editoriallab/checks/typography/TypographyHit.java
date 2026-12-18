// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.typography;

import com.digitilius.editoriallab.entity.FindingType;

/** One typography violation before overlap resolution and fingerprinting. */
record TypographyHit(
        String ruleId,
        int start,
        int end,
        String replacement,
        FindingType type,
        String title,
        String explanation) {}