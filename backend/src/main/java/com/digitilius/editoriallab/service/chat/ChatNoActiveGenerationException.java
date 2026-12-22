// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service.chat;

import java.util.UUID;

/** No in-flight chat generation exists for cancel. */
public class ChatNoActiveGenerationException extends RuntimeException {

    private final UUID articleId;

    public ChatNoActiveGenerationException(UUID articleId) {
        super("No active chat generation for article " + articleId);
        this.articleId = articleId;
    }

    public UUID getArticleId() {
        return articleId;
    }
}