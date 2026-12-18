// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.model;

import java.util.UUID;

/** Plain text of a source document attached to the article. */
public record SourceDocText(UUID sourceDocumentId, String title, String plainText) {}