// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.files;

import io.jmix.core.FileRef;

/**
 * A stored file resolved for download through a signed URL.
 *
 * @param attachment {@code true} to make browsers download the file instead of showing it
 */
public record ServedFile(FileRef file, String contentType, String fileName, boolean attachment) {
}
