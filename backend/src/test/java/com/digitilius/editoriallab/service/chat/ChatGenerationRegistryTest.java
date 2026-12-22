// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service.chat;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ChatGenerationRegistryTest {

    @Test
    void singleFlightPerArticle() {
        ChatGenerationRegistry registry = new ChatGenerationRegistry();
        UUID articleId = UUID.randomUUID();
        ActiveChatGeneration first = new ActiveChatGeneration(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        registry.reserve(articleId, first);
        assertThat(registry.get(articleId)).contains(first);

        ActiveChatGeneration second = new ActiveChatGeneration(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        assertThatThrownBy(() -> registry.reserve(articleId, second))
                .isInstanceOf(ChatGenerationInProgressException.class);

        registry.remove(articleId);
        registry.reserve(articleId, second);
        assertThat(registry.get(articleId)).contains(second);
    }
}