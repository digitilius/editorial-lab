// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.conversion;

import org.springframework.lang.Nullable;

import java.util.UUID;

/**
 * An image referenced by an imported document: {@code mediaId} is already written into the document's
 * {@code image} node; {@code source} is the image target from the Pandoc AST (for docx, a path relative
 * to the import work directory, for example {@code ./media/image1.png}).
 */
public record StagedImage(UUID mediaId, String source, @Nullable String alt) {
}
