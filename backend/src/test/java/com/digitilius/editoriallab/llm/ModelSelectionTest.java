// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.llm;

import online.digitilius.llmconnection.entity.LlmConnectionPurpose;
import online.digitilius.llmconnection.runtime.LlmConnectionSnapshot;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ModelSelectionTest {

    private final ModelSelector selector = new ModelSelector();

    @Test
    void usesPromptVersionModelWhenHintHasNoMapping() {
        LlmConnectionSnapshot snapshot = snapshotWithChatModel("connection-model");
        assertThat(selector.effectiveModel(ModelHint.STRONG, "prompt-model", snapshot))
                .isEqualTo("prompt-model");
    }

    @Test
    void usesSnapshotChatModelWhenPromptModelBlank() {
        LlmConnectionSnapshot snapshot = snapshotWithChatModel("connection-model");
        assertThat(selector.effectiveModel(null, "  ", snapshot)).isEqualTo("connection-model");
    }

    @Test
    void hintWithoutMappingFallsThroughToPromptModel() {
        LlmConnectionSnapshot snapshot = snapshotWithChatModel("connection-model");
        assertThat(selector.effectiveModel(ModelHint.CHEAP, "prompt-model", snapshot))
                .isEqualTo("prompt-model");
    }

    private static LlmConnectionSnapshot snapshotWithChatModel(String chatModel) {
        return new LlmConnectionSnapshot(
                UUID.randomUUID(),
                "code",
                "openai",
                LlmConnectionPurpose.CHAT,
                "https://example.test",
                "sk-test",
                chatModel,
                null,
                null,
                null,
                null,
                false);
    }
}