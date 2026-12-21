// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.input;

import com.digitilius.editoriallab.checks.model.SourceDocText;
import java.util.List;
import java.util.UUID;

/** Supplies plain text of source documents for check input assembly. */
public interface SourceDocTextProvider {

    List<SourceDocText> textsForArticle(UUID articleId, UUID textVersionId);
}