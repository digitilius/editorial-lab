// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service.chat;

import com.digitilius.editoriallab.llm.ChatTurn;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

@Component("editlab_ChatHistoryTrimmer")
public class ChatHistoryTrimmer {

    private static final String ELLIPSIS = "…";

    private final ChatProperties properties;

    public ChatHistoryTrimmer(ChatProperties properties) {
        this.properties = properties;
    }

    public List<ChatTurn> trim(List<ChatTurn> turns) {
        if (turns == null || turns.isEmpty()) {
            return List.of();
        }
        List<ChatTurn> working = new ArrayList<>(turns.size());
        for (ChatTurn turn : turns) {
            if (turn == null) {
                continue;
            }
            String content = truncateMessage(turn.content());
            working.add(new ChatTurn(turn.role(), content));
        }
        int maxMessages = properties.getHistory().getMaxMessages();
        int maxChars = properties.getHistory().getMaxChars();
        while (working.size() > maxMessages || totalChars(working) > maxChars) {
            if (working.isEmpty()) {
                break;
            }
            working.removeFirst();
        }
        return List.copyOf(working);
    }

    public static String formatHistoryVar(List<ChatTurn> turns) {
        if (turns == null || turns.isEmpty()) {
            return "";
        }
        StringBuilder text = new StringBuilder();
        for (ChatTurn turn : turns) {
            String role = turn.role() == null ? "user" : turn.role();
            text.append(role).append(": ").append(turn.content()).append('\n');
        }
        return text.toString().trim();
    }

    private String truncateMessage(String content) {
        if (content == null) {
            return "";
        }
        int limit = properties.getMessageMaxChars();
        if (content.length() <= limit) {
            return content;
        }
        if (limit <= ELLIPSIS.length()) {
            return ELLIPSIS.substring(0, limit);
        }
        return content.substring(0, limit - ELLIPSIS.length()) + ELLIPSIS;
    }

    private static int totalChars(List<ChatTurn> turns) {
        int sum = 0;
        for (ChatTurn turn : turns) {
            sum += turn.content() == null ? 0 : turn.content().length();
        }
        return sum;
    }
}