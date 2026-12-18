// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import java.util.UUID;

/** Thrown when a check run is requested for an article with no committed text version. */
public class ArticleHasNoCommittedVersionException extends RuntimeException {

    private final UUID articleId;

    public ArticleHasNoCommittedVersionException(UUID articleId) {
        super("Article has no committed version: " + articleId);
        this.articleId = articleId;
    }

    public UUID getArticleId() {
        return articleId;
    }
}