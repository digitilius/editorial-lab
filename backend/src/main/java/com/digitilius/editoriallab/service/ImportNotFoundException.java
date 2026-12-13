// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import java.util.UUID;

/**
 * The import does not exist, is not visible to the current user or was uploaded by someone else.
 */
public class ImportNotFoundException extends RuntimeException {

    private final UUID importId;

    public ImportNotFoundException(UUID importId) {
        super("Import not found: " + importId);
        this.importId = importId;
    }

    public UUID getImportId() {
        return importId;
    }
}
