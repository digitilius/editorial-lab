// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service.chat;

import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Component("editlab_ChatGenerationRegistry")
public class ChatGenerationRegistry {

    private final ConcurrentHashMap<UUID, ActiveChatGeneration> activeByArticle = new ConcurrentHashMap<>();

    public void reserve(UUID articleId, ActiveChatGeneration generation) {
        ActiveChatGeneration previous = activeByArticle.putIfAbsent(articleId, generation);
        if (previous != null) {
            throw new ChatGenerationInProgressException(articleId);
        }
    }

    public Optional<ActiveChatGeneration> get(UUID articleId) {
        return Optional.ofNullable(activeByArticle.get(articleId));
    }

    public void remove(UUID articleId) {
        activeByArticle.remove(articleId);
    }
}