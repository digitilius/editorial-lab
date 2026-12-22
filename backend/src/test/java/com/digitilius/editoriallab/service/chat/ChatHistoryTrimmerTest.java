// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service.chat;

import com.digitilius.editoriallab.llm.ChatTurn;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ChatHistoryTrimmerTest {

    @Test
    void dropsOldestUntilMessageAndCharLimits() {
        ChatProperties properties = new ChatProperties();
        properties.getHistory().setMaxMessages(2);
        properties.getHistory().setMaxChars(20);
        properties.setMessageMaxChars(100);
        ChatHistoryTrimmer trimmer = new ChatHistoryTrimmer(properties);

        List<ChatTurn> turns = List.of(
                new ChatTurn("user", "one"),
                new ChatTurn("assistant", "two"),
                new ChatTurn("user", "three-four-five"));
        List<ChatTurn> trimmed = trimmer.trim(turns);

        assertThat(trimmed).hasSize(2);
        assertThat(trimmed.getFirst().content()).isEqualTo("two");
        assertThat(trimmed.getLast().content()).isEqualTo("three-four-five");
    }

    @Test
    void truncatesOversizedMessage() {
        ChatProperties properties = new ChatProperties();
        properties.setMessageMaxChars(5);
        ChatHistoryTrimmer trimmer = new ChatHistoryTrimmer(properties);

        List<ChatTurn> trimmed = trimmer.trim(List.of(new ChatTurn("user", "abcdefgh")));
        assertThat(trimmed.getFirst().content()).endsWith("…");
        assertThat(trimmed.getFirst().content().length()).isLessThanOrEqualTo(5);
    }
}