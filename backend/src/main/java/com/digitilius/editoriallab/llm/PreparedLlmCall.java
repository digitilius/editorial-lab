// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.llm;

import com.digitilius.editoriallab.entity.PromptVersion;
import online.digitilius.llmconnection.runtime.LlmConnectionSnapshot;

record PreparedLlmCall(
        CallContext ctx,
        ResolvedConnection resolved,
        PromptVersion promptVersion,
        LlmConnectionSnapshot snapshot,
        String systemPrompt,
        String userPrompt,
        String effectiveModel,
        String promptCode) {}