// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.anchor;

/** Invalid anchor offsets or unknown block for deterministic resolution. */
public final class AnchorBoundsException extends IllegalArgumentException {

    public AnchorBoundsException(String message) {
        super(message);
    }
}