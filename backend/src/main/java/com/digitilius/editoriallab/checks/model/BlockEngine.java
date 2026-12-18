// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.model;

/** How a check block produces results. */
public enum BlockEngine {
    DETERMINISTIC,
    LLM,
    HYBRID
}