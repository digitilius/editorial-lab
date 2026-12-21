// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.support;

import com.digitilius.editoriallab.checks.input.SourceDocTextProvider;
import com.digitilius.editoriallab.checks.model.SourceDocText;
import java.util.List;
import java.util.UUID;

/** Mutable {@link SourceDocTextProvider} for Step415 acceptance tests. */
public final class Step415MutableSourceProvider implements SourceDocTextProvider {

    private volatile List<SourceDocText> sources = List.of();

    public void setSources(List<SourceDocText> next) {
        sources = List.copyOf(next);
    }

    public void clear() {
        sources = List.of();
    }

    @Override
    public List<SourceDocText> textsForArticle(UUID articleId, UUID textVersionId) {
        return List.copyOf(sources);
    }
}