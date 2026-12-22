// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service.chat;

import java.util.UUID;

public class ChatMessageNotFoundException extends RuntimeException {

    private final UUID messageId;

    public ChatMessageNotFoundException(UUID messageId) {
        super("Chat message not found: " + messageId);
        this.messageId = messageId;
    }

    public UUID getMessageId() {
        return messageId;
    }
}