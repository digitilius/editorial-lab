// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.llm;

import online.digitilius.llmconnection.runtime.LlmConnectionSnapshot;
import online.digitilius.llmconnection.runtime.LlmUsage;
import org.springframework.lang.Nullable;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;

final class ScriptedModelInvoker implements ModelInvoker {

    private final Deque<Object> steps = new ArrayDeque<>();

    void thenReturn(String content, int promptTokens, int completionTokens) {
        steps.add(new ReturnStep(content, new LlmUsage(promptTokens, completionTokens, null), "gpt-test"));
    }

    void thenFail(RuntimeException failure) {
        steps.add(failure);
    }

    int remaining() {
        return steps.size();
    }

    void reset() {
        steps.clear();
    }

    @Override
    public ModelInvocationResult invoke(
            LlmConnectionSnapshot snapshot, @Nullable String systemPrompt, String userPrompt) {
        Object step = steps.removeFirst();
        if (step instanceof RuntimeException failure) {
            throw failure;
        }
        ReturnStep returned = (ReturnStep) step;
        return new ModelInvocationResult(
                returned.content(), returned.usage(), returned.model(), Duration.ofMillis(5));
    }

    private record ReturnStep(String content, LlmUsage usage, String model) {}
}