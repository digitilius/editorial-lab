// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.llm;

import online.digitilius.llmconnection.runtime.LlmConnectionSnapshot;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * Pure model name resolution: hint → prompt version model → connection chat model.
 */
@Component
public class ModelSelector {

    /**
     * @return effective chat model id for the call
     */
    public String effectiveModel(ModelHint hint, String promptVersionModel, LlmConnectionSnapshot snapshot) {
        String fromHint = mapHint(hint);
        if (StringUtils.hasText(fromHint)) {
            return fromHint;
        }
        if (StringUtils.hasText(promptVersionModel)) {
            return promptVersionModel;
        }
        return snapshot != null ? snapshot.chatModel() : null;
    }

    private static String mapHint(ModelHint hint) {
        if (hint == null) {
            return null;
        }
        // TODO(question): CHEAP/STRONG/DEFAULT mapping — no admin mapping exists yet; fall through.
        return null;
    }
}