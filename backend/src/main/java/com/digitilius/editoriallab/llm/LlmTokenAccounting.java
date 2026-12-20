// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.llm;

import online.digitilius.llmconnection.runtime.LlmUsage;
import org.springframework.lang.Nullable;

final class LlmTokenAccounting {

    private LlmTokenAccounting() {}

    static TokenCounts fromUsage(
            @Nullable LlmUsage usage, String systemPrompt, String userPrompt, @Nullable String content) {
        if (usage != null && usage.promptTokens() != null && usage.completionTokens() != null) {
            return new TokenCounts(usage.promptTokens(), usage.completionTokens(), false);
        }
        int input = estimateChars(systemPrompt) + estimateChars(userPrompt);
        int output = estimateChars(content);
        return new TokenCounts(input, output, true);
    }

    static int estimateChars(String text) {
        if (text == null || text.isEmpty()) {
            return 0;
        }
        return Math.max(1, text.length() / 4);
    }

    record TokenCounts(int input, int output, boolean estimated) {}
}