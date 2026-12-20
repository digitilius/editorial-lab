// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process.guard;

/** Article state transitions evaluated by {@link FindingGuard} before panel actions (wired in 5.7). */
public enum GuardedTransition {

    /** REVIEW → MEANING_CLOSED (panel: close-meaning). */
    CLOSE_MEANING,

    /** MEANING_CLOSED → READY_TO_RELEASE (panel: ready). */
    READY,

    /** READY_TO_RELEASE → PUBLISHED (panel: publish). */
    PUBLISH
}