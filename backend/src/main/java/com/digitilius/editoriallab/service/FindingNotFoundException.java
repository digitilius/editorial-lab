// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import java.util.UUID;

/**
 * Thrown when a finding does not exist or is hidden from the current user by row-level roles.
 */
public class FindingNotFoundException extends RuntimeException {

    private final UUID findingId;

    public FindingNotFoundException(UUID findingId) {
        super("Finding not found: " + findingId);
        this.findingId = findingId;
    }

    public UUID getFindingId() {
        return findingId;
    }
}