// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.llm;

/** Runtime preference for model cost/capability; concrete mapping is configuration-driven. */
public enum ModelHint {
    CHEAP,
    DEFAULT,
    STRONG
}