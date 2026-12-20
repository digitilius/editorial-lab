// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.llm;

import online.digitilius.llmconnection.runtime.LlmConnectionSnapshot;

final class SnapshotWithModel {

    private SnapshotWithModel() {}

    static LlmConnectionSnapshot apply(LlmConnectionSnapshot snapshot, String effectiveModel) {
        if (effectiveModel == null || effectiveModel.isBlank() || effectiveModel.equals(snapshot.chatModel())) {
            return snapshot;
        }
        return new LlmConnectionSnapshot(
                snapshot.id(),
                snapshot.code(),
                snapshot.provider(),
                snapshot.purpose(),
                snapshot.baseUrl(),
                snapshot.apiKey(),
                effectiveModel,
                snapshot.embeddingModel(),
                snapshot.temperature(),
                snapshot.maxTokens(),
                snapshot.pricePer1k(),
                snapshot.fromEnvironment());
    }
}