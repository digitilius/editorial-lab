// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service.chat;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "editorial.chat")
public class ChatProperties {

    private final History history = new History();
    private int messageMaxChars = 32_000;
    private int contextMaxChars = 100_000;

    public History getHistory() {
        return history;
    }

    public int getMessageMaxChars() {
        return messageMaxChars;
    }

    public void setMessageMaxChars(int messageMaxChars) {
        this.messageMaxChars = messageMaxChars;
    }

    public int getContextMaxChars() {
        return contextMaxChars;
    }

    public void setContextMaxChars(int contextMaxChars) {
        this.contextMaxChars = contextMaxChars;
    }

    public static class History {
        private int maxMessages = 40;
        private int maxChars = 120_000;

        public int getMaxMessages() {
            return maxMessages;
        }

        public void setMaxMessages(int maxMessages) {
            this.maxMessages = maxMessages;
        }

        public int getMaxChars() {
            return maxChars;
        }

        public void setMaxChars(int maxChars) {
            this.maxChars = maxChars;
        }
    }
}