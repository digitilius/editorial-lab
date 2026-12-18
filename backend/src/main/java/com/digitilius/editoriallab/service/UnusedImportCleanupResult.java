// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

/** Counters from a single {@link UnusedImportCleanupService#runOnce()} execution. */
public record UnusedImportCleanupResult(int importsRemoved, int filesRemoved, int failures) {
}