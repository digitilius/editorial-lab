// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service.chat;

import java.util.UUID;

/** Another chat generation is already active for the article. */
public class ChatGenerationInProgressException extends RuntimeException {

    private final UUID articleId;

    public ChatGenerationInProgressException(UUID articleId) {
        super("Chat generation already in progress for article " + articleId);
        this.articleId = articleId;
    }

    public UUID getArticleId() {
        return articleId;
    }
}