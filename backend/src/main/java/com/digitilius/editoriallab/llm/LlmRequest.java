// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.llm;

import org.springframework.lang.Nullable;

import java.util.List;
import java.util.Map;

/**
 * Inputs for a gateway call. {@code outputSchema} is required when {@code outputType} is not
 * {@link String}{@code .class}; enforcement is implemented in track 4.3.
 */
public record LlmRequest<T>(
        String promptCode,
        Map<String, Object> vars,
        List<ChatTurn> history,
        Class<T> outputType,
        JsonSchema outputSchema,
        ModelHint modelHint,
        Integer maxOutputTokens,
        @Nullable String promptSuffix) {

    public LlmRequest(
            String promptCode,
            Map<String, Object> vars,
            List<ChatTurn> history,
            Class<T> outputType,
            JsonSchema outputSchema,
            ModelHint modelHint,
            Integer maxOutputTokens) {
        this(promptCode, vars, history, outputType, outputSchema, modelHint, maxOutputTokens, null);
    }
}