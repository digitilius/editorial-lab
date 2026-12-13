// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.files;

import java.util.Optional;
import java.util.UUID;

/**
 * Resolves the file behind a signed URL of one {@link FileKind}.
 * <p>
 * Called with system authentication: the access check was done when the URL was issued, and the
 * signature proves that.
 */
public interface SignedFileSource {

    FileKind kind();

    Optional<ServedFile> find(UUID id);
}
