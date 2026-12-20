// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.llm;

import online.digitilius.llmconnection.runtime.LlmConnectionSnapshot;
import online.digitilius.llmconnection.runtime.LlmStreamChunk;
import org.springframework.lang.Nullable;
import reactor.core.publisher.Flux;

interface ModelInvoker {

    ModelInvocationResult invoke(LlmConnectionSnapshot snapshot, @Nullable String systemPrompt, String userPrompt);

    Flux<LlmStreamChunk> stream(LlmConnectionSnapshot snapshot, @Nullable String systemPrompt, String userPrompt);
}