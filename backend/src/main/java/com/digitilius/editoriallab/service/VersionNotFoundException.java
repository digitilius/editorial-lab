// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import java.util.UUID;

/**
 * Thrown when a text version does not exist or is hidden from the current user by row-level roles.
 */
public class VersionNotFoundException extends RuntimeException {

    private final UUID versionId;

    public VersionNotFoundException(UUID versionId) {
        super("Text version not found: " + versionId);
        this.versionId = versionId;
    }

    public UUID getVersionId() {
        return versionId;
    }
}