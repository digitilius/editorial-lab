// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import java.util.UUID;

/**
 * Thrown when an article does not exist or is hidden from the current user by row-level roles.
 * The two cases are not distinguished, so that hidden articles do not leak their existence.
 */
public class ArticleNotFoundException extends RuntimeException {

    private final UUID articleId;

    public ArticleNotFoundException(UUID articleId) {
        super("Article not found: " + articleId);
        this.articleId = articleId;
    }

    public UUID getArticleId() {
        return articleId;
    }
}
