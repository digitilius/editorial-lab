// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service.writer;

import java.util.UUID;

/** Another writer draft job is already active for the article. */
public class WriterDraftInProgressException extends RuntimeException {

    private final UUID articleId;

    public WriterDraftInProgressException(UUID articleId) {
        super("Writer draft already in progress for article " + articleId);
        this.articleId = articleId;
    }

    public UUID getArticleId() {
        return articleId;
    }
}