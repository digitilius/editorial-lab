// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.llm;

import online.digitilius.llmconnection.runtime.LlmChatResult;
import online.digitilius.llmconnection.runtime.LlmConnectionSnapshot;
import online.digitilius.llmconnection.runtime.LlmStreamChunk;
import online.digitilius.llmconnection.service.LlmConnectionService;
import reactor.core.publisher.Flux;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;

@Component
class DefaultModelInvoker implements ModelInvoker {

    private final LlmConnectionService llmConnectionService;

    DefaultModelInvoker(LlmConnectionService llmConnectionService) {
        this.llmConnectionService = llmConnectionService;
    }

    @Override
    public ModelInvocationResult invoke(
            LlmConnectionSnapshot snapshot, @Nullable String systemPrompt, String userPrompt) {
        Instant start = Instant.now();
        LlmChatResult result = llmConnectionService.chatWithResult(snapshot, systemPrompt, userPrompt);
        Duration latency = Duration.between(start, Instant.now());
        return new ModelInvocationResult(result.content(), result.usage(), result.model(), latency);
    }

    @Override
    public Flux<LlmStreamChunk> stream(
            LlmConnectionSnapshot snapshot, @Nullable String systemPrompt, String userPrompt) {
        return llmConnectionService.streamWithUsage(snapshot, systemPrompt, userPrompt);
    }
}