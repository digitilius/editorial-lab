// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.llm;

import java.util.List;

/**
 * Formats prior turns into a labelled block prepended to the user prompt. The add-on client is
 * single-turn ({@code system} + {@code user} only); this is not true multi-turn chat — roles and
 * ordering are preserved for context, but history is not sent as separate API messages and must not
 * be logged.
 */
final class ChatHistoryFormatter {

    private static final String BEGIN = "--- Conversation history ---";
    private static final String END = "--- End conversation history ---";

    private ChatHistoryFormatter() {}

    static String prependHistory(List<ChatTurn> history, String renderedTemplate) {
        if (history == null || history.isEmpty()) {
            return renderedTemplate;
        }
        StringBuilder block = new StringBuilder();
        block.append(BEGIN).append('\n');
        for (ChatTurn turn : history) {
            String role = turn.role() == null ? "User" : capitalizeRole(turn.role());
            block.append(role).append(": ").append(turn.content()).append('\n');
        }
        block.append(END).append("\n\n");
        block.append(renderedTemplate);
        return block.toString();
    }

    private static String capitalizeRole(String role) {
        if (role.isEmpty()) {
            return role;
        }
        return Character.toUpperCase(role.charAt(0)) + role.substring(1);
    }
}