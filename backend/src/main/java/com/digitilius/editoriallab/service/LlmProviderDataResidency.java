// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import online.digitilius.llmconnection.entity.LlmProviders;
import org.springframework.lang.Nullable;

/**
 * Maps add-on LLM provider ids to whether user content may leave Russia ({@code dataLeavesRussia} in the API).
 * Unknown providers are treated as foreign ({@code true}).
 */
public final class LlmProviderDataResidency {

    private LlmProviderDataResidency() {
    }

    public static boolean dataLeavesRussia(@Nullable String providerId) {
        if (providerId == null || providerId.isBlank()) {
            return true;
        }
        String normalized = providerId.trim();
        if (normalized.equals(LlmProviders.OPENAI_COMPATIBLE) || normalized.equals(LlmProviders.OPENROUTER)) {
            return true;
        }
        // Extend when the add-on registers Russian-hosted providers (dataLeavesRussia → false).
        return true;
    }
}