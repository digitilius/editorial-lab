// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.conversion;

import com.digitilius.editoriallab.document.NormalizedDocument;

import java.util.List;

/**
 * Result of an import: the normalized document, user-facing warnings about dropped or simplified
 * content, and the images the document references.
 */
public record ImportedDocument(NormalizedDocument document, List<String> warnings, List<StagedImage> images) {
}
