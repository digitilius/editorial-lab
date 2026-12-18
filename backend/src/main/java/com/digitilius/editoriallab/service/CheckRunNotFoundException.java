// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import java.util.UUID;

/** Thrown when a check run does not exist or is hidden from the current user by row-level roles. */
public class CheckRunNotFoundException extends RuntimeException {

    private final UUID runId;

    public CheckRunNotFoundException(UUID runId) {
        super("Check run not found: " + runId);
        this.runId = runId;
    }

    public UUID getRunId() {
        return runId;
    }
}