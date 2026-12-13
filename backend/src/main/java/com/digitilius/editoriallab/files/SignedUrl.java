// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.files;

import java.net.URI;
import java.time.Instant;

/**
 * A signed temporary file URL and the moment it stops working.
 */
public record SignedUrl(URI url, Instant expiresAt) {
}
