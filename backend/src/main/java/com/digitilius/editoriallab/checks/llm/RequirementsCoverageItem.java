// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.llm;

import java.util.List;

public record RequirementsCoverageItem(
        String requirement,
        String verdict,
        List<RequirementsEvidenceQuote> evidenceQuotes,
        String comment) {}