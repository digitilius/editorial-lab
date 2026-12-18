// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.model;

/** Whether a block inspects each text block or the whole document. */
public enum BlockScope {
    BLOCK,
    DOCUMENT
}