// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process.guard;

/** Mirrors OpenAPI {@code Blocker.kind}. */
public enum BlockerKind {

    FINDING,
    RUN,
    REQUIREMENT,
    OTHER
}