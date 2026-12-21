// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.llm;

public record FactsVerificationClaim(
        String id, String status, String sourceId, String snippet, String explanation) {}